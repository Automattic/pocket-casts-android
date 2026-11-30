# Fire TV releases

For every final release and hotfix, commit `metadata/amazon/<version>.json` on
its release branch before finalization. Use the approved, customer-facing notes
for **each locale on the Amazon listing**. For example, a listing with just
US English could use the following format.

```json
{
  "en-US": "You can now resume the last episode you played from your TV."
}
```

The preparation job reads the versioned file from the release branch, or from
`main` if the file or branch is missing. To correct missing or invalid notes,
update that file, follow **Prepare Amazon Fire TV draft** from the finalization
build, and retry **Amazon Fire TV prepare** in the linked build. It downloads
the signed TV APK and version code from the original Play build.

## CI configuration and the first draft

1. An Amazon Developer Console admin creates a security profile and attaches it
   to the App Submission API for the account owning Pocket Casts. Provide
   `AMAZON_APPSTORE_CLIENT_ID` and `AMAZON_APPSTORE_CLIENT_SECRET` in the
   environment of the Amazon jobs on the trusted release agent. The Amazon
   submission job also needs a Buildkite token with `read_builds` for Pocket Casts Android in `BUILDKITE_API_TOKEN`
   (or `BUILDKITE_TOKEN`) to read the preparation record across builds.
2. Leave `AMAZON_FIRE_TV_AUTO_SUBMIT` unset during the first preparation.
   In the Amazon Developer Console open the draft's App Files, confirm the
   expected version and notes, and check that Fire TV devices are selected
   and Fire tablets are deselected. CI compares device selections before
   and after each replacement. It stops if the listing has multiple APKs.
3. Once verified, set `AMAZON_FIRE_TV_AUTO_SUBMIT=true` in the Amazon
   submission job's environment before starting the **Start Rollout** milestone. A successful
   Play rollout then submits the matching draft for Amazon review. Amazon
   releases the update to eligible devices after approval.

Amazon permits one open edit per listing. If a console edit or another version
is in progress, inspect its owner and status before retrying. See the Amazon
job's log and Buildkite annotation for the result. Retry **only that Amazon
job**, including after correcting credentials. An interrupted preparation can
resume from its original build. If Amazon accepted an edit creation before
Buildkite could record it, inspect that edit in the console before proceeding.

[Amazon API authentication](https://developer.amazon.com/docs/app-submission-api/auth) ·
[Edit lifecycle and APK replacement](https://developer.amazon.com/docs/app-submission-api/flows)
