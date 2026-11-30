# frozen_string_literal: true

require 'digest'
require_relative 'amazon_appstore'

# Coordinate the two Amazon edit operations across finalization and production rollout.
class FireTvRelease
  FINAL_VERSION = /\A\d+\.\d+(?:\.\d+)?\z/

  def initialize(store:, receipts:, version:)
    raise "Expected a final release or hotfix, got #{version.inspect}" unless FINAL_VERSION.match?(version)

    @store = store
    @receipts = receipts
    @version = version
  end

  def prepare(apk_path:, code:, notes:)
    unless notes.is_a?(Hash) && !notes.empty? &&
           notes.values.all? { |text| text.is_a?(String) && !['', '-'].include?(text.strip) }
      raise 'Provide nonempty, approved Fire TV release notes for each listing locale'
    end

    artifact = { 'version' => @version, 'version_code' => code, 'sha256' => Digest::SHA256.file(apk_path).hexdigest }
    receipt = draft_for(artifact)
    id = receipt.fetch('edit')
    if receipt['ready_etag']
      verify_ready(receipt)
      if receipt.fetch('notes') == notes
        @receipts.save(receipt) # Retry a failed publication of the ready marker.
        return 'Fire TV draft already prepared.'
      end
      receipt = receipt.except('ready_etag', 'notes')
      @receipts.save(receipt)
    end

    receipt = replace_binary(receipt, apk_path)
    @store.update_notes(id, notes)
    @store.validate(id)
    _, ready_etag = @store.edit(id)
    raise 'Amazon returned no ETag for the prepared edit' if ready_etag.to_s.empty?

    @receipts.save(receipt.merge('ready_etag' => ready_etag, 'notes' => notes))
    'Fire TV draft prepared. Device targeting matches the original APK.'
  end

  def submit(code:)
    active = @store.active_edit
    return 'No open Amazon edit.' unless active

    id = active.fetch('id')
    receipt = @receipts.prepared(@version, id)
    raise 'The open Amazon edit has no completed preparation for this release. Inspect the draft.' unless receipt
    raise "Prepared Fire TV versionCode does not match rollout #{code}" unless receipt.fetch('version_code') == code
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

  def draft_for(artifact)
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
    id, code = receipt.values_at('edit', 'version_code')
    apk, etag = @store.tv_apk(id)
    apk_id = apk.fetch('id')
    current = apk.fetch('versionCode')
    targets = @store.targeting(id, apk_id)
    unless receipt.key?('targeting')
      raise "Fire TV versionCode #{code} must exceed the existing #{current}" unless code > current

      receipt = receipt.merge('apk' => apk_id, 'previous_code' => current, 'targeting' => targets)
      @receipts.save(receipt)
    end
    check_targets(receipt, apk_id, targets)
    return receipt if current == code

    raise 'The original draft APK changed. Inspect the Amazon console.' unless current == receipt.fetch('previous_code')

    uploaded = @store.replace_apk(id, apk_id, etag, path)
    raise 'Unexpected versionCode after APK replacement' unless uploaded.fetch('versionCode') == code

    check_targets(receipt, uploaded.fetch('id'), @store.targeting(id, uploaded.fetch('id')))
    receipt
  end

  def verify_ready(receipt)
    id = receipt.fetch('edit')
    _, etag = @store.edit(id)
    raise 'The Amazon edit changed after preparation. Inspect the draft.' unless etag == receipt.fetch('ready_etag')

    apk, = @store.tv_apk(id)
    raise 'Unexpected TV versionCode in the draft' unless apk.fetch('versionCode') == receipt.fetch('version_code')
    raise 'The Amazon release notes changed after preparation' unless @store.release_notes(id) == receipt.fetch('notes')

    check_targets(receipt, apk.fetch('id'), @store.targeting(id, apk.fetch('id')))
    etag
  end

  def check_targets(receipt, apk_id, targets)
    return if receipt.fetch('apk') == apk_id && receipt.fetch('targeting') == targets

    raise 'Fire TV APK identity or device targeting changed. Check Fire TV and tablet selections in the console.'
  end
end
