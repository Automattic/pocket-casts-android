# frozen_string_literal: true

require 'digest'
require 'json'
require 'net/http'
require 'open3'

# The two release phases run in different builds. Only the original preparation
# build can resume a partial draft. The rollout build reads its completed receipt.
class FireTvBuildkite
  RECEIPT = 'amazon-fire-tv-receipt'
  READY = 'amazon-fire-tv-ready'
  SUBMITTED = 'amazon-fire-tv-submitted'

  def local
    value = agent('get', RECEIPT, '--default', 'null')
    JSON.parse(value)
  end

  def save(receipt)
    agent('set', RECEIPT, JSON.generate(receipt))
    return unless receipt['ready_etag']

    agent('set', READY, key(receipt.fetch('version'), receipt.fetch('edit')))
  end

  def prepared(version, edit_id)
    builds = lookup(READY, version, edit_id)
    builds.each do |build|
      receipt = JSON.parse(build.fetch('meta_data').fetch(RECEIPT))
      return receipt if receipt['version'] == version && receipt['edit'] == edit_id && receipt['ready_etag']
    end
    nil
  end

  def submitted?(version, edit_id)
    !lookup(SUBMITTED, version, edit_id).empty?
  end

  def mark_submitted(version, edit_id)
    agent('set', SUBMITTED, key(version, edit_id))
  end

  private

  def key(version, edit_id)
    Digest::SHA256.hexdigest("#{version}/#{edit_id}")
  end

  def agent(*args)
    output, status = Open3.capture2('buildkite-agent', 'meta-data', *args)
    raise "Buildkite metadata #{args.first} failed" unless status.success?

    output.strip
  end

  def lookup(field, version, edit_id)
    uri = URI('https://api.buildkite.com/v2/organizations/automattic/pipelines/pocket-casts-android/builds')
    marker = key(version, edit_id)
    uri.query = URI.encode_www_form("meta_data[#{field}]" => marker, branch: 'main', exclude_jobs: true)
    token = ENV['BUILDKITE_API_TOKEN'] || ENV.fetch('BUILDKITE_TOKEN')
    response = Net::HTTP.start(uri.host, uri.port, use_ssl: true, open_timeout: 10, read_timeout: 30) do |http|
      http.get(uri.request_uri, 'Authorization' => "Bearer #{token}")
    end
    raise "Could not read Buildkite release metadata (HTTP #{response.code})" unless response.is_a?(Net::HTTPSuccess)

    # Only release automation runs, never a pull request with the same branch name.
    JSON.parse(response.body).select do |build|
      build['pull_request'].nil? && build['source'] == 'trigger_job' &&
        build.dig('meta_data', 'pipeline_file') == 'release-pipelines/fire-tv.yml' &&
        build.dig('meta_data', field) == marker
    end
  end
end
