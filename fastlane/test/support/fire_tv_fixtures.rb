# frozen_string_literal: true

require_relative '../../lib/fire_tv_release'

# Test doubles for Amazon's HTTP API and cross-build metadata.
module FireTvFixtures
  # In-memory HTTP transport. Exercise the real paths, JSON bodies, ETags, and
  # APK stream, including when the store has accepted a write but CI retries.
  class Store < AmazonAppstore
    Reply = Struct.new(:body, :etag) do
      def [](header)
        etag if header == 'ETag'
      end
    end

    attr_accessor :active, :status, :version_code, :targets, :drop_target, :commit_status, :validation_error, :edit_etag
    attr_reader :commits, :replacements, :listing

    def initialize
      @active = false
      @status = 'DRAFT'
      @version_code = 159_465
      @edit_etag = 'edit-1'
      @listing = { 'language' => 'en-US', 'title' => 'Pocket Casts', 'recentChanges' => 'Old notes' }
      @targets = { 'amazonDevices' => [{ 'id' => 'fire-tv', 'status' => 'ENABLED' },
                                       { 'id' => 'tablet', 'status' => 'DISABLED' }] }
      @commits = 0
      @replacements = 0
      super(client_id: 'client', client_secret: 'secret')
    end

    def send_request(uri, message)
      return Reply.new('{"access_token":"token"}') if uri.host == 'api.amazon.com'

      raise 'Bad authorization' unless message['Authorization'] == 'Bearer token'

      prefix = "/api/appstore/v1/applications/#{APP_ID}/edits"
      raise 'Wrong app' unless uri.path.start_with?(prefix)

      path = uri.path.delete_prefix(prefix)
      result = if path.include?('/apks')
                 apk_request(message, path)
               elsif path.include?('/listings')
                 listing_request(message, path)
               else
                 edit_request(message, path)
               end
      return result if result.is_a?(Reply)

      Reply.new(result && JSON.generate(result), @edit_etag)
    end

    def edit_request(message, path)
      case [message.method, path]
      when ['GET', '']
        @active ? { 'id' => 'edit', 'status' => status } : nil
      when ['POST', '']
        raise 'Duplicate edit' if @active

        @active = true
        { 'id' => 'edit' }
      when ['GET', '/edit']
        { 'id' => 'edit', 'status' => status }
      when ['POST', '/edit/validate']
        raise 'Validation failed' if @validation_error

        {}
      when ['POST', '/edit/commit']
        raise 'Wrong commit ETag' unless message['If-Match'] == @edit_etag

        if @commit_status
          @status = @commit_status
          raise RequestError.new('POST', path, 412)
        end
        @commits += 1
        {}
      else
        raise "Unexpected edit request #{message.method} #{path}"
      end
    end

    def apk_request(message, path)
      case [message.method, path]
      when ['GET', '/edit/apks']
        [{ 'id' => 'tv' }]
      when ['GET', '/edit/apks/tv']
        Reply.new(JSON.generate(id: 'tv', versionCode: @version_code), 'apk-tag')
      when ['GET', '/edit/apks/tv/targeting']
        @targets
      when ['PUT', '/edit/apks/tv/replace']
        raise 'Wrong APK or ETag' unless message.body_stream.read == 'signed APK' && message['If-Match'] == 'apk-tag'

        @version_code = 159_466
        @replacements += 1
        @targets['amazonDevices'].pop if @drop_target
        { 'id' => 'tv', 'versionCode' => @version_code }
      else
        raise "Unexpected APK request #{message.method} #{path}"
      end
    end

    def listing_request(message, path)
      case [message.method, path]
      when ['GET', '/edit/listings']
        { 'listings' => { 'en-US' => @listing } }
      when ['GET', '/edit/listings/en-US']
        Reply.new(JSON.generate(@listing), 'notes-etag')
      when ['PUT', '/edit/listings/en-US']
        raise 'Wrong listing ETag' unless message['If-Match'] == 'notes-etag'

        @listing = JSON.parse(message.body)
      else
        raise "Unexpected listing request #{message.method} #{path}"
      end
    end
  end

  # Mimics the durable metadata shared by two different CI builds.
  class Receipts
    attr_reader :local

    def save(receipt)
      @local = receipt
    end

    def prepared(version, id)
      local if local && local['ready_etag'] && local['version'] == version && local['edit'] == id
    end

    def mark_submitted(version, id)
      @submitted = [version, id]
    end

    def submitted?(version, id)
      @submitted == [version, id]
    end
  end
end
