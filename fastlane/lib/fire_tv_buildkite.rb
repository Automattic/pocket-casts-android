# frozen_string_literal: true

require 'digest'
require 'json'
require 'open3'

# The two release phases run in different builds. Only the original preparation
# build can resume a partial draft. The rollout build reads its completed receipt.
class FireTvBuildkite
  RECEIPT = 'amazon-fire-tv-receipt'
  READY = 'amazon-fire-tv-ready'
  SUBMITTED = 'amazon-fire-tv-submitted'

  def local
    JSON.parse(agent('get', RECEIPT, '--default', 'null'))
  end

  def save(receipt)
    agent('set', RECEIPT, JSON.generate(receipt))
    return unless receipt['ready_etag']

    agent('set', READY, key(receipt.fetch('version'), receipt.fetch('edit')))
  end

  def prepared(version, edit_id)
    matching_builds(READY, version, edit_id).each do |build|
      receipt = JSON.parse(build.dig(:meta_data, RECEIPT.to_sym))
      return receipt if receipt['version'] == version && receipt['edit'] == edit_id && receipt['ready_etag']
    end
    nil
  end

  def submitted?(version, edit_id)
    matching_builds(SUBMITTED, version, edit_id).any?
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

  def pipeline_builds(**filters)
    require 'buildkit'

    token = ENV['BUILDKITE_API_TOKEN'] || ENV.fetch('BUILDKITE_TOKEN')
    client = Buildkit.new(token: token, endpoint: Buildkit::Client::DEFAULT_ENDPOINT)
    client.pipeline_builds('automattic', 'pocket-casts-android', **filters)
  end

  def matching_builds(field, version, edit_id)
    marker = key(version, edit_id)
    builds = pipeline_builds(branch: 'main', exclude_jobs: true, "meta_data[#{field}]" => marker)

    # `pipeline_file` is set outside this repo, by the upload step in the pipeline's Buildkite settings.
    builds.select do |build|
      build[:pull_request].nil? && build[:source] == 'trigger_job' &&
        build.dig(:meta_data, :pipeline_file) == 'release-pipelines/fire-tv.yml' &&
        build.dig(:meta_data, field.to_sym) == marker
    end
  end
end
