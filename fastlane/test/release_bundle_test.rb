# frozen_string_literal: true

require 'minitest/autorun'
require 'open3'
require 'tmpdir'
require_relative '../lib/helpers'

# Checks the release scanner and the files made available to Buildkite and Play.
class ReleaseBundleTest < Minitest::Test
  SCANNER = File.expand_path('../../.buildkite/commands/scan-release.sh', __dir__)

  def setup
    @dir = Dir.mktmpdir
    @source = File.join(@dir, 'app release.aab')
    @destination = File.join(@dir, 'artifacts', 'app-1.aab')
    @signed_apk = File.join(@dir, 'artifacts', 'app-1.apk')
    File.write(@source, 'test bundle')
  end

  def teardown
    FileUtils.remove_entry(@dir)
  end

  # Like Fastlane's sh, stop on a nonzero exit. Run the real wrapper with a test toolkit.
  def sh(*)
    env = { 'A8C_CI_TOOLKIT_PLUGIN_DIR' => @dir, 'EXPECTED_PACKAGE' => @source }
    output, @scan_status = Open3.capture2e(env, *)
    raise output unless @scan_status.success?
  end

  def install_scanner(code)
    tool = File.join(@dir, 'bin', 'scan_shipped_secrets')
    FileUtils.mkdir_p(File.dirname(tool))
    File.write(tool, <<~SH)
      #!/bin/sh
      [ "$1" = --baseline ] && [ -f "$2" ] && [ "$3" = "$EXPECTED_PACKAGE" ] || exit 3
      echo "$2" > "#{@dir}/baseline"
      exit #{code}
    SH
    File.chmod(0o755, tool)
  end

  def test_only_stages_the_scanned_bundle_on_success
    install_scanner(0)
    stage_release_package(source: @source, destination: @destination, scanner: [SCANNER, 'app'])
    assert_equal File.read(@source), File.read(@destination)
  end

  def test_each_app_uses_its_own_baseline
    install_scanner(0)
    %w[app wear automotive tv].each do |app|
      stage_release_package(source: @source, destination: @destination, scanner: [SCANNER, app])
      assert_equal "#{app}.yml", File.basename(File.read(File.join(@dir, 'baseline')).strip)
    end
  end

  def test_unapproved_or_incomplete_scans_leave_no_bundle_for_buildkite_or_play
    [1, 2].each do |code|
      install_scanner(code)
      assert_raises(RuntimeError) { stage_release_package(source: @source, destination: @destination, scanner: [SCANNER, 'app']) }
      assert_equal code, @scan_status.exitstatus
      refute_path_exists @destination
    end
  end

  def test_missing_toolkit_fails_before_the_build
    output, status = Open3.capture2e({ 'A8C_CI_TOOLKIT_PLUGIN_DIR' => @dir }, SCANNER, 'app', '--check')
    assert_equal 2, status.exitstatus
    assert_includes output, 'PATH'
  end

  def test_checks_the_play_generated_phone_apk_before_sharing_it
    install_scanner(0)
    stage_play_apk(destination: @signed_apk, scanner: [SCANNER, 'app']) do |path|
      @source = path
      assert_equal '.apk', File.extname(path)
      refute_path_exists @signed_apk
      File.write(path, 'signed APK')
    end
    assert_predicate @scan_status, :success?
    assert_equal 'signed APK', File.read(@signed_apk)
    refute_path_exists @source
  end

  def test_rejected_play_apk_never_reaches_the_artifacts_directory
    install_scanner(1)
    assert_raises(RuntimeError) do
      stage_play_apk(destination: @signed_apk, scanner: [SCANNER, 'app']) do |path|
        @source = path
        File.write(path, 'signed APK')
      end
    end
    assert_equal 1, @scan_status.exitstatus
    refute_path_exists @source
    refute_path_exists File.dirname(@signed_apk)
  end

  def test_explicit_bash_invocation_cannot_upload_a_rejected_apk
    commands = File.join(@dir, 'commands')
    FileUtils.mkdir_p(commands)
    script = 'assemble-release-apk.sh'
    FileUtils.cp([SCANNER, File.join(File.dirname(SCANNER), script)], commands)
    FileUtils.cp_r(File.expand_path('../../.buildkite/shipped-secrets', __dir__), @dir)
    %w[commands/restore-cache.sh commands/install-secrets.sh install_gems gradlew].each { |name| File.symlink('/usr/bin/true', File.join(@dir, name)) }
    agent = File.join(@dir, 'buildkite-agent')
    File.write(agent, "#!/bin/sh\necho \"$4\" >> uploads\n")
    File.chmod(0o755, agent)
    env = { 'A8C_CI_TOOLKIT_PLUGIN_DIR' => @dir, 'PATH' => "#{@dir}:#{ENV.fetch('PATH')}", 'BUILDKITE' => 'true' }
    uploads = File.join(@dir, 'uploads')
    %w[app wear automotive tv].each do |app|
      apk = "#{app}/build/outputs/apk/release/test app.apk"
      FileUtils.mkdir_p(File.join(@dir, File.dirname(apk)))
      FileUtils.touch(File.join(@dir, apk))
      [1, 2, 0].each do |code|
        install_scanner(code)
        output, status = Open3.capture2e(env.merge('EXPECTED_PACKAGE' => apk), 'bash', File.join(commands, script), app, chdir: @dir)
        assert_equal code, status.exitstatus, output
        code.zero? ? assert_equal(apk, File.read(uploads).chomp) : refute_path_exists(uploads)
      end
      File.delete(uploads)
    end
  end
end
