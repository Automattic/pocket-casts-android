# Fire TV releases

## Release notes

Before finalizing a release or hotfix, commit `metadata/amazon/<version>.json` to
the release branch. Include approved, customer-facing notes for every locale on
the Amazon listing. For a listing with only US English, the file could look like this.

```json
{
  "en-US": "You can now resume the last episode you played from your TV."
}
```

Finalization prepares an Amazon draft using the signed TV APK from the Play
build. With automatic submission enabled, **Start Rollout** sends the draft to
Amazon for review after the Play rollout succeeds.

## One-time setup

1. Have an Amazon Developer Console admin link a security profile to the App
   Submission API for the Pocket Casts account. Set `AMAZON_APPSTORE_CLIENT_ID`
   and `AMAZON_APPSTORE_CLIENT_SECRET` on the trusted Amazon jobs.
2. Give the submission job a Buildkite token with `read_builds` for Pocket Casts
   Android via `BUILDKITE_API_TOKEN` or `BUILDKITE_TOKEN`. It uses this to find
   the draft prepared at finalization.
3. Leave `AMAZON_FIRE_TV_AUTO_SUBMIT` unset for the first draft. In the Amazon
   console, verify the version and notes. Under **App Files**, confirm that Fire TV
   devices are selected and Fire tablets are deselected. Then set
   `AMAZON_FIRE_TV_AUTO_SUBMIT=true` on the submission job before **Start Rollout**.

## Retrying an Amazon job

Follow the Fire TV trigger in Buildkite and retry the failed job in the linked
build. A prepare retry reuses the original APK and reads the notes again from
`release/<version>`, falling back to `main` if the branch or file is missing.

Amazon allows one open edit per listing. If CI can't identify the draft as its
own, inspect it in the console before retrying. Also check **App Files** if CI
reports multiple APKs or a change in device targeting.

[Amazon API authentication](https://developer.amazon.com/docs/app-submission-api/auth) ·
[Edit lifecycle and APK replacement](https://developer.amazon.com/docs/app-submission-api/flows)
