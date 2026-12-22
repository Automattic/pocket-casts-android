# frozen_string_literal: true

require 'minitest/autorun'
require 'tempfile'
require_relative 'support/fire_tv_fixtures'

# Release workflow tests using the Amazon HTTP contract.
class FireTvReleaseTest < Minitest::Test
  def setup
    @store = FireTvFixtures::Store.new
    @receipts = FireTvFixtures::Receipts.new
  end

  def release(version: '8.23.1', version_code: 159_466)
    FireTvRelease.new(store: @store, receipts: @receipts, version: version, version_code: version_code)
  end

  def prepare(notes = { 'en-US' => 'Approved TV notes' })
    Tempfile.create('fire-tv') do |apk|
      File.write(apk.path, 'signed APK')
      release.prepare(apk_path: apk.path, notes: notes)
    end
  end

  def test_hotfix_is_prepared_then_committed_only_once
    2.times { prepare }
    assert_equal 1, @store.replacements
    assert_equal 'Pocket Casts', @store.listing['title']
    assert_equal 'Approved TV notes', @store.listing['recentChanges']
    assert_equal 0, @store.commits
    2.times { release.submit }
    assert_equal 1, @store.commits
  end

  def test_no_active_edit_is_a_noop_and_foreign_edits_are_left_alone
    assert_match(/No open/, release.submit)
    @store.active = true
    assert_raises(RuntimeError) { prepare }
    assert_raises(RuntimeError) { release.submit }
    assert_equal 0, @store.replacements
    assert_equal 0, @store.commits
  end

  def test_partial_preparation_can_resume_without_replacing_again
    @store.validation_error = true
    assert_raises(RuntimeError) { prepare }
    assert_raises(RuntimeError) { release.submit }
    @store.validation_error = false
    prepare
    assert_equal 1, @store.replacements
    assert_match(/submitted for Amazon review/, release.submit)
  end

  def test_targeting_change_is_detected_even_on_retry
    @store.drop_target = true
    2.times do
      error = assert_raises(RuntimeError) { prepare }
      assert_match(/targeting changed/, error.message)
    end
    assert_nil @receipts.local['ready_etag']
    assert_raises(RuntimeError) { release.submit }
  end

  def test_release_and_version_code_must_match_at_submission
    prepare
    assert_raises(RuntimeError) { release(version: '8.24').submit }
    assert_raises(RuntimeError) { release(version_code: 159_467).submit }
    @store.version_code += 1
    assert_raises(RuntimeError) { release.submit }
    assert_equal 0, @store.commits
  end

  def test_manual_changes_after_preparation_block_submission
    prepare
    @store.edit_etag = 'manually-edited'
    assert_raises(RuntimeError) { release.submit }
    assert_raises(RuntimeError) { prepare }
    assert_equal 0, @store.commits
  end

  def test_only_confirmed_in_review_precondition_is_expected
    prepare
    @store.commit_status = 'DRAFT'
    assert_raises(AmazonAppstore::RequestError) { release.submit }
    @store.commit_status = 'IN_REVIEW'
    release.submit
    assert @receipts.submitted?('8.23.1', 'edit')
  end

  def test_placeholder_notes_are_rejected_before_opening_an_edit
    ['', '-', ' '].each do |text|
      assert_raises(RuntimeError) { prepare('en-US' => text) }
      refute @store.active
    end
  end

  def test_notes_can_be_corrected_after_partial_or_completed_preparation
    assert_raises(RuntimeError) { prepare('fr-FR' => 'Bonjour') }
    assert_nil @receipts.local['ready_etag']
    prepare
    prepare('en-US' => 'Corrected notes')
    assert_equal 1, @store.replacements
    assert_equal 'Corrected notes', @store.listing['recentChanges']
    release.submit
    assert_equal 1, @store.commits
  end

  def test_manual_listing_edit_is_detected_even_with_the_same_edit_etag
    prepare
    @store.listing['recentChanges'] = 'Someone changed the draft'
    assert_raises(RuntimeError) { release.submit }
    assert_equal 0, @store.commits
  end

  def test_rc_and_stale_binary_are_rejected
    assert_raises(RuntimeError) { release(version: '8.23-rc-2') }
    @store.version_code = 159_467
    assert_raises(RuntimeError) { prepare }
    assert_equal 0, @store.replacements
  end
end
