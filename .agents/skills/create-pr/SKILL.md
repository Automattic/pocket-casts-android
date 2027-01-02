---
name: create-pr
description: Create a pull request
allowed-tools: Read, Write, Bash(which gh), Bash(gh --version), Bash(git diff *), Bash(git log *), Bash(gh pr create --repo Automattic/pocket-casts-android *), Bash(gh pr edit --repo Automattic/pocket-casts-android *), Bash(gh label list --repo Automattic/pocket-casts-android *), Bash(gh api repos/Automattic/pocket-casts-android/*)
---

# Create Pull Request

Create a draft PR against `main`.

## Context

Commits on this branch:
!`git log main..HEAD --oneline 2>/dev/null`

## Requirements

- [GitHub CLI (`gh`)](https://cli.github.com/) must be installed and authenticated.

## Steps

1. Verify `gh` is installed by running `which gh`. If it is not found, stop and tell the user to install it.
2. Read the diff with `git diff main...HEAD` to understand all changes.
3. Create the PR using `gh pr create --draft --base main` using the
template below. Fill in every section:
- **Description**: Start with a one-sentence plain-language summary of what the change
does, written for someone who has not seen the code: no file names, class names, or
API names. Then, in following paragraphs, explain why the change was needed and how it
works (not just *what* files changed). Keep the whole description proportionate to the
size of the change: a small change needs little more than the opening sentence.
- **Fixes**: Link the Linear/GitHub issue by its full URL so it can be clicked, not just its ID:
`Fixes https://linear.app/a8c/issue/<ID>` (for example `https://linear.app/a8c/issue/PCDROID-123`).
A GitHub issue in this repo can stay `Fixes #123`. If unknown, ask the user.
- **Testing Instructions**: Concrete numbered steps someone can follow to verify.
- **Screenshots**: Note whether screenshots are applicable. If UI changed and screenshots or
recordings exist (for example from a device test in this session), attach them yourself: see
[Attaching screenshots](#attaching-screenshots). Ask the user to add them only when there are none.
- **Checklist**: Keep as-is for the author to check off.
- **CHANGELOG**: If user-facing, remind the user to add a CHANGELOG.md entry.
4. Add one of the following labels to the PR using `gh pr edit --add-label`:
   - `[Type] Bug` — Not functioning as intended.
   - `[Type] Feature` — Adding a new feature.
   - `[Type] Enhancement` — Improve an existing feature.
   - `[Type] Tech Debt` — Involving upgrades or refactoring to maintain or enhance the codebase.
   - `[Type] Tooling` — Related to the Gradle build scripts and the setup or maintenance of the project build process.
   - `[Type] Core` — Core infrastructure changes.
   - `[Type] Other` — Issues not covered by other types, such as refactoring and documentation.
5. Add an `[Area]` label that matches the changes. Run `gh label list --search "[Area]"` to find the best match, then apply with `gh pr edit --add-label`.
6. Set the milestone to the current one (not past its due date). Run `gh api repos/Automattic/pocket-casts-android/milestones --jq '[.[] | select(.due_on) | select((.due_on | fromdateiso8601) >= now)] | sort_by(.due_on) | .[0].title'` to find it, then apply with `gh pr edit --milestone`.
7. After creating the PR, output the PR URL.

## Attaching screenshots

`gh` 2.99.0 or later uploads images and videos with `--attach` and rewrites each local path in the
body to its `https://github.com/user-attachments/assets/...` URL. Check the version with `gh --version`;
on an older `gh`, ask the user to upgrade or to add the media by hand.

1. Write the body to `body.md` in a scratch directory outside the working tree (the session's scratchpad,
   or `/tmp`), so it can't be committed by accident. Leave the screenshots where they already are (for
   example where a device test saved them): don't copy them. Reference each one with Markdown syntax and
   its path relative to `body.md`'s directory: `![Dark theme, before](../device-test/shots/dark-before.png)`.
   `gh` rewrites Markdown images only, not HTML `<img>` tags. Markdown images inside table cells work.
2. For a fix, put the images in a table with one row per state and Before | After columns.
3. Upload with the body, passing each screenshot's full path to `--attach`:
   `gh pr create --repo Automattic/pocket-casts-android ... --body-file <dir>/body.md --attach <shots>/dark-before.png --attach <shots>/dark-after.png`,
   or the same flags on `gh pr edit --repo Automattic/pocket-casts-android <PR>` for an existing PR.
   Up to 50 files per command.
4. Read the body back (`gh api repos/Automattic/pocket-casts-android/pulls/<PR> --jq .body`) and check
   that every local path became a `user-attachments` URL. When some uploads fail, `gh` still updates the
   PR (or still creates it) but exits non-zero and leaves the failed paths in the body. Retry with
   `gh pr edit --repo Automattic/pocket-casts-android <PR> --body-file <dir>/body.md --attach ...`,
   also when the failure happened during `gh pr create`: the PR already exists, so running
   `gh pr create` again fails.

Never commit screenshots to the repository to host them.

## Description Examples

Too much detail up front, the reader has to decode the code to learn what changed:

> On Android TV, episode rows (`TvEpisodeListItem`) forward `onClick` to the underlying
> TV `Card`, which fires on the remote's DPAD-center / SELECT (ENTER). The Podcast
> Details and Playlist Details screens passed `onClick = {}`, so ...

Same PR, opening with the plain-language sentence first:

> On Android TV, pressing SELECT on an episode in a podcast or playlist now plays it and
> opens the Now Playing screen, instead of doing nothing.
>
> Episode rows (`TvEpisodeListItem`) forward `onClick` to the underlying TV `Card`, but
> the Podcast Details and Playlist Details screens passed `onClick = {}`, so ...

## PR Template

![[.github/pull_request_template.md]]
