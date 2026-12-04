# frozen_string_literal: true

require 'minitest/autorun'
require_relative '../lib/fire_tv_buildkite'

# The fixture keeps the lookup fields from Android rollout build 21303.
class FireTvBuildkiteTest < Minitest::Test
  def setup
    @receipts = FireTvBuildkite.new
    @rollout = JSON.parse(<<~JSON, symbolize_names: true)
      {
        "source": "api",
        "pull_request": null,
        "meta_data": { "pipeline_file": "release-pipelines/update-rollouts.yml" }
      }
    JSON
    @marker = Digest::SHA256.hexdigest('8.23.1/edit-123')
    @receipt = { 'version' => '8.23.1', 'edit' => 'edit-123', 'ready_etag' => 'etag' }
    @metadata = {
      pipeline_file: 'release-pipelines/fire-tv.yml',
      'amazon-fire-tv-ready': @marker,
      'amazon-fire-tv-receipt': JSON.generate(@receipt)
    }
  end

  def test_rollout_finds_the_receipt_written_by_the_fire_tv_child_build
    prepare_build = @rollout.merge(source: 'trigger_job', meta_data: @metadata)
    list_builds = lambda do |**filters|
      assert_equal({ branch: 'main', exclude_jobs: true, 'meta_data[amazon-fire-tv-ready]' => @marker }, filters)
      [prepare_build]
    end
    @receipts.stub(:pipeline_builds, list_builds) do
      assert_equal @receipt, @receipts.prepared('8.23.1', 'edit-123')
    end
  end

  def test_other_builds_cannot_supply_a_fire_tv_receipt
    trigger = @rollout.merge(source: 'trigger_job', meta_data: @metadata)
    builds = [
      @rollout.merge(meta_data: @metadata),
      trigger.merge(pull_request: { id: '123' }),
      trigger.merge(meta_data: @metadata.merge(@rollout.fetch(:meta_data))),
      trigger.merge(env: { PIPELINE: 'release-pipelines/fire-tv.yml' }, meta_data: @metadata.except(:pipeline_file)),
      trigger.merge(meta_data: @metadata.merge('amazon-fire-tv-ready': 'other-release'))
    ]
    @receipts.stub(:pipeline_builds, builds) do
      assert_nil @receipts.prepared('8.23.1', 'edit-123')
    end
  end
end
