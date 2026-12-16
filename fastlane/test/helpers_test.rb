# frozen_string_literal: true

require 'minitest/autorun'
require 'open3'
require 'tmpdir'
require_relative '../lib/helpers'

class ReleaseBundleTest < Minitest::Test
  SCANNER = File.expand_path('../../.buildkite/commands/scan-phone-release.sh', __dir__)

  def setup
    @dir = Dir.mktmpdir
    @source = File.join(@dir, 'app release.aab')
    @destination = File.join(@dir, 'artifacts', 'app-1.aab')
    File.write(@source, 'test bundle')
  end

  def teardown
    FileUtils.remove_entry(@dir)
  end

  # Like Fastlane's sh, stop on a nonzero exit. Run the real wrapper with a test toolkit.
  def sh(*args)
    env = { 'A8C_CI_TOOLKIT_PLUGIN_DIR' => @dir, 'EXPECTED_BUNDLE' => @source }
    system(env, *args, exception: true)
  end

  def install_scanner(code)
    tool = File.join(@dir, 'bin', 'scan_shipped_secrets')
    FileUtils.mkdir_p(File.dirname(tool))
    File.write(tool, <<~SH)
      #!/bin/sh
      [ "$1" = --baseline ] && [ -f "$2" ] && [ "$3" = "$EXPECTED_BUNDLE" ] || exit 3
      exit #{code}
    SH
    File.chmod(0o755, tool)
  end

  def test_only_stages_the_scanned_bundle_on_success
    install_scanner(0)
    stage_release_bundle(source: @source, destination: @destination, scanner: SCANNER)
    assert_equal File.read(@source), File.read(@destination)
  end

  def test_other_apps_can_stage_without_the_phone_scanner
    stage_release_bundle(source: @source, destination: @destination, scanner: nil)
    assert_equal File.read(@source), File.read(@destination)
  end

  def test_unapproved_or_incomplete_scans_leave_no_bundle_for_buildkite_or_play
    [1, 2].each do |code|
      install_scanner(code)
      assert_raises(RuntimeError) { stage_release_bundle(source: @source, destination: @destination, scanner: SCANNER) }
      assert_equal code, $?.exitstatus
      refute_path_exists @destination
    end
  end

  def test_missing_toolkit_fails_before_the_build
    output, status = Open3.capture2e({ 'A8C_CI_TOOLKIT_PLUGIN_DIR' => @dir }, SCANNER, '--check')
    assert_equal 2, status.exitstatus
    assert_includes output, 'PATH'
  end
end

# Tests the project-specific helpers used to build the release Slack announcements.
class FastlaneHelpersTest < Minitest::Test
  def test_rollout_announcement_omits_the_milestone_when_it_is_not_set
    assert_equal ':announcement: `7.94` has started rolling out to 20% of users.',
                 rollout_announcement(track: 'beta', percent: 0.2, version: '7.94')
  end

  def test_rollout_announcement_includes_the_milestone_when_it_is_set
    assert_equal ':announcement: `7.94` (Milestone 7.94) has started rolling out to 50% of users.',
                 rollout_announcement(track: 'production', percent: 0.5, version: '7.94', milestone: '(Milestone 7.94)')
  end

  def test_rollout_announcement_covers_the_percentages_the_scenarios_use
    expected = {
      ['beta', 0.2] => ':announcement: `7.94` has started rolling out to 20% of users.',
      ['beta', 1.0] => ':announcement: `7.94` has started rolling out to 100% of users.',
      ['production', 0.1] => ':announcement: `7.94` has started rolling out to 10% of users.',
      ['production', 0.5] => ':announcement: `7.94` has started rolling out to 50% of users.',
      ['production', 1.0] => ':announcement: `7.94` has started rolling out to 100% of users.'
    }

    expected.each do |(track, percent), message|
      assert_equal message, rollout_announcement(track: track, percent: percent, version: '7.94')
    end
  end

  def test_rollout_announcement_reports_a_1_percent_production_rollout_as_a_submission
    assert_equal ':announcement: `7.94` has been submitted to the Production track for Google to review.',
                 rollout_announcement(track: 'production', percent: 0.01, version: '7.94', milestone: '(Milestone 7.94)')
  end

  def test_rollout_announcement_treats_1_percent_beta_as_an_ordinary_rollout
    assert_equal ':announcement: `7.94` has started rolling out to 1% of users.',
                 rollout_announcement(track: 'beta', percent: 0.01, version: '7.94')
  end

  # A percentage the message would round to 1% must take the submission branch, otherwise the
  # announced number and the submission check disagree.
  def test_rollout_announcement_ties_the_submission_check_to_the_announced_percentage
    assert_equal ':announcement: `7.94` has been submitted to the Production track for Google to review.',
                 rollout_announcement(track: 'production', percent: 0.014, version: '7.94')
  end

  def test_rollout_announcement_trims_surrounding_whitespace
    assert_equal ':announcement: `7.94` (Milestone 7.94) has started rolling out to 20% of users.',
                 rollout_announcement(track: 'beta', percent: 0.2, version: "\t7.94\n", milestone: ' (Milestone 7.94) ')
  end

  def test_rollout_announcement_drops_a_blank_milestone_rather_than_padding_the_subject
    ['', "  \n", nil].each do |milestone|
      assert_equal ':announcement: `7.94` has started rolling out to 20% of users.',
                   rollout_announcement(track: 'beta', percent: 0.2, version: '7.94', milestone: milestone)
    end
  end

  def test_rollout_announcement_names_the_variants_that_were_not_rolled_out
    assert_equal <<~MESSAGE.chomp,
      :announcement: `7.94` has started rolling out to 20% of users.
      :warning: Not rolled out to automotive, wear — Google Play had no matching release.
    MESSAGE
                 rollout_announcement(track: 'beta', percent: 0.2, version: '7.94', skipped_apps: %w[automotive wear])
  end

  def test_rollout_announcement_flags_skipped_variants_on_the_submission_message_too
    assert_equal <<~MESSAGE.chomp,
      :announcement: `7.94` has been submitted to the Production track for Google to review.
      :warning: Not rolled out to wear — Google Play had no matching release.
    MESSAGE
                 rollout_announcement(track: 'production', percent: 0.01, version: '7.94', skipped_apps: ['wear'])
  end

  def test_rollout_announcement_flags_a_missing_version_for_investigation
    ['', "  \n", nil].each do |version|
      assert_equal <<~MESSAGE.chomp,
        :announcement: An unknown version has started rolling out to 50% of users.
        :warning: Version unavailable. This is unexpected, please investigate.
      MESSAGE
                   rollout_announcement(track: 'production', percent: 0.5, version: version)
    end
  end

  def test_rollout_announcement_flags_a_missing_version_on_the_submission_message_too
    assert_equal <<~MESSAGE.chomp,
      :announcement: An unknown version has been submitted to the Production track for Google to review.
      :warning: Version unavailable. This is unexpected, please investigate.
      :warning: Not rolled out to wear — Google Play had no matching release.
    MESSAGE
                 rollout_announcement(track: 'production', percent: 0.01, version: nil, skipped_apps: ['wear'])
  end

  def test_rollout_announcement_keeps_the_original_wording_when_every_variant_rolled_out
    assert_equal ':announcement: `7.94` has started rolling out to 20% of users.',
                 rollout_announcement(track: 'beta', percent: 0.2, version: '7.94', skipped_apps: [])
  end
end
