# frozen_string_literal: true

require 'minitest/autorun'
require 'tempfile'
require_relative 'support/fire_tv_fixtures'

# Release workflow tests using the Amazon HTTP contract.
class FireTvReleaseTest < Minitest::Test
  def setup
    @store = FireTvFixtures::Store.new
    @receipts = FireTvFixtures::Receipts.new
    @release = FireTvRelease.new(store: @store, receipts: @receipts, version: '8.23.1')
    @apk = Tempfile.new('fire-tv')
    @apk.write('signed APK')
    @apk.close
  end

  def teardown
    @apk.unlink
  end

  def prepare(notes = { 'en-US' => 'Approved TV notes' })
    @release.prepare(apk_path: @apk.path, code: 159_466, notes: notes)
  end

  def test_hotfix_is_prepared_then_committed_only_once
    2.times { prepare }
    assert_equal 1, @store.replacements
    assert_equal 'Pocket Casts', @store.listing['title']
    assert_equal 'Approved TV notes', @store.listing['recentChanges']
    assert_equal 0, @store.commits
    2.times { @release.submit(code: 159_466) }
    assert_equal 1, @store.commits
  end

  def test_no_active_edit_is_a_noop_and_foreign_edits_are_left_alone
    assert_match(/No open/, @release.submit(code: 159_466))
    @store.active = true
    assert_raises(RuntimeError) { prepare }
    assert_raises(RuntimeError) { @release.submit(code: 159_466) }
    assert_equal [0, 0], [@store.replacements, @store.commits]
  end

  def test_partial_preparation_can_resume_without_replacing_again
    @store.validation_error = true
    assert_raises(RuntimeError) { prepare }
    assert_raises(RuntimeError) { @release.submit(code: 159_466) }
    @store.validation_error = false
    prepare
    assert_equal 1, @store.replacements
    @release.submit(code: 159_466)
    assert_equal 1, @store.commits
  end

  def test_targeting_change_is_detected_even_on_retry
    @store.drop_target = true
    2.times { assert_match(/targeting changed/, assert_raises(RuntimeError) { prepare }.message) }
    assert_nil @receipts.local['ready_etag']
    assert_raises(RuntimeError) { @release.submit(code: 159_466) }
  end

  def test_release_and_version_code_must_match_at_submission
    prepare
    other = FireTvRelease.new(store: @store, receipts: @receipts, version: '8.24')
    assert_raises(RuntimeError) { other.submit(code: 159_466) }
    assert_raises(RuntimeError) { @release.submit(code: 159_467) }
    @store.version_code += 1
    assert_raises(RuntimeError) { @release.submit(code: 159_466) }
    assert_equal 0, @store.commits
  end

  def test_manual_changes_after_preparation_block_submission
    prepare
    @store.edit_etag = 'manually-edited'
    assert_raises(RuntimeError) { @release.submit(code: 159_466) }
    assert_raises(RuntimeError) { prepare }
    assert_equal 0, @store.commits
  end

  def test_only_confirmed_in_review_precondition_is_expected
    prepare
    @store.commit_status = 'DRAFT'
    assert_raises(AmazonAppstore::RequestError) { @release.submit(code: 159_466) }
    @store.commit_status = 'IN_REVIEW'
    @release.submit(code: 159_466)
    assert @receipts.submitted?('8.23.1', 'edit')
  end

  def test_notes_must_cover_listing_locales_and_have_real_content
    ['', '-', ' '].each do |text|
      assert_raises(RuntimeError) { prepare('en-US' => text) }
      refute @store.active
    end
    assert_raises(RuntimeError) { prepare('fr-FR' => 'Bonjour') }
    assert_nil @receipts.local['ready_etag']
    prepare
    assert_equal 1, @store.replacements
  end

  def test_approved_notes_can_be_corrected_by_retrying_the_prepare_step
    prepare
    prepare('en-US' => 'Corrected notes')
    assert_equal 1, @store.replacements
    assert_equal 'Corrected notes', @store.listing['recentChanges']
    @release.submit(code: 159_466)
    assert_equal 1, @store.commits
  end

  def test_manual_listing_edit_is_detected_even_with_the_same_edit_etag
    prepare
    @store.listing['recentChanges'] = 'Someone changed the draft'
    assert_raises(RuntimeError) { @release.submit(code: 159_466) }
    assert_equal 0, @store.commits
  end

  def test_rc_and_stale_binary_are_rejected
    assert_raises(RuntimeError) { FireTvRelease.new(store: @store, receipts: @receipts, version: '8.23-rc-2') }
    @store.version_code = 159_467
    assert_raises(RuntimeError) { prepare }
    assert_equal 0, @store.replacements
  end
end
