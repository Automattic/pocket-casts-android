# frozen_string_literal: true

require 'fileutils'
require 'tmpdir'

SUBMISSION_ROLLOUT_PERCENTAGE = 1

# Buildkite collects artifacts even on failure. Only stage approved phone packages.
def stage_release_package(source:, destination:, scanner:)
  sh(scanner, source) if scanner
  FileUtils.mkdir_p(File.dirname(destination))
  FileUtils.cp(source, destination)
end

# Play generates a new APK from the uploaded bundle. Keep the download outside
# the artifact directory until the exact file going to GitHub passes its scan.
def stage_play_apk(destination:, scanner:)
  return yield(destination) unless scanner

  Dir.mktmpdir('play-apk') do |dir|
    source = File.join(dir, File.basename(destination))
    yield source
    stage_release_package(source: source, destination: destination, scanner: scanner)
  end
end

# The rollout announcement message for Slack.
#
# @param track [String] The Google Play track the rollout is for, either `beta` or `production`.
# @param percent [Float] The rollout percentage, between 0 and 1.
# @param version [String, nil] The version the announcement is about. A blank version still posts, flagged for investigation.
# @param milestone [String, nil] The milestone to name alongside the version, when there is one.
# @param skipped_apps [Array<String>] Variants Google Play had no matching release for.
# @return [String] The slack message body to use, typically in a call to the `slack()` fastlane action
#
def rollout_announcement(track:, percent:, version:, milestone: nil, skipped_apps: [])
  version = version.to_s.strip
  version_label = version.empty? ? 'An unknown version' : "`#{version}`"
  subject = [version_label, milestone.to_s.strip].reject(&:empty?).join(' ')

  percentage = (percent * 100).round
  message = if track == 'production' && percentage == SUBMISSION_ROLLOUT_PERCENTAGE
              ":announcement: #{version_label} has been submitted to the Production track for Google to review."
            else
              ":announcement: #{subject} has started rolling out to #{percentage}% of users."
            end

  warnings = []
  warnings << ':warning: Version unavailable. This is unexpected, please investigate.' if version.empty?
  warnings << ":warning: Not rolled out to #{skipped_apps.join(', ')} — Google Play had no matching release." unless skipped_apps.empty?

  [message, *warnings].join("\n")
end
