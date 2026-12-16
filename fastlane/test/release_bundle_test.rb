# frozen_string_literal: true

require 'minitest/autorun'
require 'open3'
require 'tmpdir'
require_relative '../lib/helpers'

# Checks the release scanner and the files made available to Buildkite and Play.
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
  def sh(*)
    env = { 'A8C_CI_TOOLKIT_PLUGIN_DIR' => @dir, 'EXPECTED_BUNDLE' => @source }
    output, @scan_status = Open3.capture2e(env, *)
    raise output unless @scan_status.success?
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
      assert_equal code, @scan_status.exitstatus
      refute_path_exists @destination
    end
  end

  def test_missing_toolkit_fails_before_the_build
    output, status = Open3.capture2e({ 'A8C_CI_TOOLKIT_PLUGIN_DIR' => @dir }, SCANNER, '--check')
    assert_equal 2, status.exitstatus
    assert_includes output, 'PATH'
  end
end
