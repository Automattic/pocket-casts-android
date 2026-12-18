# frozen_string_literal: true

require 'digest'
require_relative 'amazon_appstore'

# Finalization prepares the draft. Production rollout can submit only that version and APK.
class FireTvRelease
  FINAL_VERSION = /\A\d+\.\d+(?:\.\d+)?\z/

  def initialize(store:, receipts:, version:, version_code:)
    raise "Expected a final release or hotfix, got #{version.inspect}" unless FINAL_VERSION.match?(version)

    @store = store
    @receipts = receipts
    @version = version
    @version_code = version_code
  end

  def prepare(apk_path:, notes:)
    unless notes.is_a?(Hash) && !notes.empty? &&
           notes.values.all? { |text| text.is_a?(String) && !['', '-'].include?(text.strip) }
      raise 'Provide nonempty, approved Fire TV release notes for each listing locale'
    end

    receipt = draft_for(apk_path)
    id = receipt.fetch('edit')
    if receipt['ready_etag']
      verify_ready(receipt)
      if receipt.fetch('notes') == notes
        @receipts.save(receipt) # Retry a failed publication of the ready marker.
        return 'Fire TV draft already prepared.'
      end
      receipt = receipt.except('ready_etag', 'notes')
      @receipts.save(receipt)
    else
      receipt = replace_binary(receipt, apk_path)
    end

    @store.update_notes(id, notes)
    @store.validate(id)
    @receipts.save(receipt.merge('ready_etag' => @store.edit_etag(id), 'notes' => notes))
    'Fire TV draft prepared. Device targeting matches the original APK.'
  end

  def submit
    active = @store.active_edit
    return 'No open Amazon edit.' unless active

    id = active.fetch('id')
    receipt = @receipts.prepared(@version, id)
    raise 'The open Amazon edit has no completed preparation for this release. Inspect the draft.' unless receipt
    raise "Expected Fire TV versionCode #{@version_code} for rollout" unless receipt.fetch('version_code') == @version_code
    return 'Amazon already has this release.' if @store.submitted?(active) || @receipts.submitted?(@version, id)

    etag = verify_ready(receipt)
    return 'No open Amazon edit following the commit attempt.' unless @store.commit(id, etag)

    @receipts.mark_submitted(@version, id)
    'Fire TV update submitted for Amazon review.'
  rescue AmazonAppstore::RequestError => e
    raise unless e.in_review

    'Amazon reports the app is already in review.'
  end

  private

  def draft_for(apk_path)
    artifact = { 'version' => @version, 'version_code' => @version_code,
                 'sha256' => Digest::SHA256.file(apk_path).hexdigest }
    active = @store.active_edit
    receipt = @receipts.local
    if receipt
      raise 'The stored draft belongs to another release artifact' unless artifact == receipt.slice(*artifact.keys)
      raise 'The original Amazon draft is no longer active' unless active&.fetch('id') == receipt.fetch('edit')

      return receipt
    end
    raise 'An Amazon edit is already open. Resolve it in the console before retrying.' if active

    receipt = artifact.merge('edit' => @store.create_edit)
    @receipts.save(receipt)
    receipt
  end

  def replace_binary(receipt, path)
    id = receipt.fetch('edit')
    apk, etag = @store.tv_apk(id)
    apk_id = apk.fetch('id')
    current = apk.fetch('versionCode')
    if receipt.key?('targeting')
      verify_targeting(receipt, apk_id)
      return receipt if current == @version_code

      raise 'The original draft APK changed. Inspect the Amazon console.' unless current == receipt.fetch('previous_code')
    else
      raise "Fire TV versionCode #{@version_code} must exceed the existing #{current}" unless @version_code > current

      receipt = receipt.merge('apk' => apk_id, 'previous_code' => current, 'targeting' => @store.targeting(id, apk_id))
      @receipts.save(receipt)
    end

    uploaded = @store.replace_apk(id, apk_id, etag, path)
    verify_apk(receipt, uploaded)
    receipt
  end

  def verify_ready(receipt)
    id = receipt.fetch('edit')
    etag = @store.edit_etag(id)
    raise 'The Amazon edit changed after preparation. Inspect the draft.' unless etag == receipt.fetch('ready_etag')

    apk, = @store.tv_apk(id)
    verify_apk(receipt, apk)
    raise 'The Amazon release notes changed after preparation' unless @store.release_notes(id) == receipt.fetch('notes')

    etag
  end

  def verify_apk(receipt, apk)
    raise 'Unexpected TV versionCode in the draft' unless apk.fetch('versionCode') == @version_code

    verify_targeting(receipt, apk.fetch('id'))
  end

  def verify_targeting(receipt, apk_id)
    targeting = @store.targeting(receipt.fetch('edit'), apk_id)
    return if receipt.fetch('apk') == apk_id && receipt.fetch('targeting') == targeting

    raise 'Fire TV APK identity or device targeting changed. Check Fire TV and tablet selections in the console.'
  end
end
