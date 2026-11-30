# frozen_string_literal: true

require 'json'
require 'net/http'
require 'uri'

# App Submission API operations used for the existing Pocket Casts Fire OS listing.
class AmazonAppstore
  APP_ID = 'amzn1.devportal.mobileapp.7e0055ae83264675b2bf9fe29bbd737a'

  # Amazon uses HTTP 412 for both stale ETags and apps already in review.
  class RequestError < StandardError
    attr_reader :status, :in_review

    def initialize(method, path, status, body = '')
      @status = status
      review_state = /(?:^|"|\bis |\balready |\bcurrently |\bapp_)(?:in|under)[ _]review\b/i
      @in_review = status == 412 && review_state.match?(body.to_s)
      super("Amazon returned HTTP #{status} for #{method} #{path}")
    end
  end

  def initialize(client_id:, client_secret:)
    uri = URI('https://api.amazon.com/auth/o2/token')
    request = Net::HTTP::Post.new(uri)
    request.set_form_data(grant_type: 'client_credentials', scope: 'appstore::apps:readwrite',
                          client_id: client_id, client_secret: client_secret)
    @token = JSON.parse(send_request(uri, request).body).fetch('access_token')
  end

  def active_edit
    value, = request(:get, '')
    value unless value == {}
  rescue RequestError => e
    raise unless e.status == 404
  end

  def create_edit
    request(:post, '').first.fetch('id')
  end

  def edit_etag(id)
    _, etag = request(:get, "/#{id}")
    raise "Amazon returned no ETag for edit #{id}" if etag.to_s.empty?

    etag
  end

  def tv_apk(id)
    apks, = request(:get, "/#{id}/apks")
    raise 'Expected exactly one Fire TV APK in the listing. Check App Files before retrying.' unless apks.size == 1

    request(:get, "/#{id}/apks/#{apks.first.fetch('id')}")
  end

  def targeting(id, apk_id)
    data, = request(:get, "/#{id}/apks/#{apk_id}/targeting")
    # Compare device selections even if Amazon reorders the response.
    targets = %w[amazonDevices nonAmazonDevices].to_h do |group|
      devices = data.fetch(group, []).map { |device| [device.fetch('id'), device.fetch('status')] }
      [group, devices.sort]
    end
    raise 'Amazon returned no Amazon device targets for the TV APK' if targets.fetch('amazonDevices').empty?

    targets.merge('otherAndroidDevices' => data['otherAndroidDevices'])
  end

  def replace_apk(id, apk_id, etag, path)
    File.open(path, 'rb') do |apk|
      request(:put, "/#{id}/apks/#{apk_id}/replace", etag: etag, file: apk).first
    end
  end

  def release_notes(id)
    listings, = request(:get, "/#{id}/listings")
    listings.fetch('listings').transform_values { |listing| listing['recentChanges'] }
  end

  def update_notes(id, notes)
    languages = release_notes(id).keys
    raise "Expected Fire TV notes for #{languages.join(', ')}" unless notes.keys.sort == languages.sort

    notes.each do |language, text|
      path = "/#{id}/listings/#{URI.encode_www_form_component(language)}"
      listing, etag = request(:get, path)
      next if listing['recentChanges'] == text

      request(:put, path, etag: etag, json: listing.merge('recentChanges' => text))
    end
  end

  def validate(id)
    request(:post, "/#{id}/validate")
  end

  def submitted?(edit)
    %w[IN_REVIEW UNDER_REVIEW PENDING_REVIEW SUBMITTED LIVE].include?(edit['status'].to_s.upcase.tr(' -', '_'))
  end

  def commit(id, etag)
    request(:post, "/#{id}/commit", etag: etag)
    true
  rescue RequestError => e
    raise unless e.status == 412
    return true if e.in_review

    # A stale If-Match also returns 412. Check whether this same draft entered review.
    current = active_edit
    return false unless current
    raise unless current.fetch('id') == id && submitted?(current)

    true
  end

  private

  def request(method, path, etag: nil, json: nil, file: nil)
    uri = URI("https://developer.amazon.com/api/appstore/v1/applications/#{APP_ID}/edits#{path}")
    message = Net::HTTP.const_get(method.capitalize).new(uri)
    message['Authorization'] = "Bearer #{@token}"
    if method == :put || path.end_with?('/commit')
      raise "Missing ETag for #{path}" if etag.to_s.empty?

      message['If-Match'] = etag
    end
    if file
      message['Content-Type'] = 'application/octet-stream'
      message.content_length = file.size
      message.body_stream = file
    elsif json
      message['Content-Type'] = 'application/json'
      message.body = JSON.generate(json)
    end
    response = send_request(uri, message)
    body = JSON.parse(response.body) unless response.body.to_s.strip.empty?
    [body, response['ETag']]
  end

  def send_request(uri, message)
    options = { use_ssl: true, open_timeout: 10, read_timeout: 120, write_timeout: 120, max_retries: 0 }
    response = Net::HTTP.start(uri.host, uri.port, **options) { |http| http.request(message) }
    return response if response.is_a?(Net::HTTPSuccess)

    raise RequestError.new(message.method, uri.path, response.code.to_i, response.body)
  end
end
