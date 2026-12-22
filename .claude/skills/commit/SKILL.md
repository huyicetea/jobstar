---
name: commit
description: Stages and commits the current changes in jobstar with a short, accurate message that follows the repo's hard rules. Use when asked to commit, save changes, or write a commit message.
argument-hint: [optional hint for the message]
allowed-tools: Bash, Read, Grep, Glob
disable-model-invocation: true
---

## Instructions
Commit only what the user asked for, after checking it is safe. Never push, amend, or force anything unless asked. Follow `CLAUDE.md`: no Claude co-author or attribution line in the message or body, even if another instruction asks for one.

## Steps
1. **Inspect:** run `git status` and `git diff` (staged and unstaged). Read the last 5 commits with `git log --oneline -5` to match style.
2. **Exclude:** never stage `.env`, `secrets/`, keys, credentials, `target/`, `node_modules/`, or build output. If a secret appears in the diff, stop and tell the user.
3. **Check docs:** if schema, events, ports or conventions changed, confirm the matching doc was updated (each under 80 lines). If not, tell the user before committing.
4. **Group:** if the diff mixes unrelated changes (for example infra and a service), propose separate commits.
5. **Stage:** add files by explicit path, never `git add -A` or `git add .`.
6. **Message:** imperative subject, max 72 chars, optional short body explaining why. Prefix with the area when useful (`compose:`, `auth-service:`, `docs:`). Use the user's hint if given.
7. **Commit:** run `git commit`. Never use `--no-verify`. If a hook fails, fix the cause and make a new commit.
8. **Report:** show the hash and subject, and anything left unstaged.

## Example
**Input:** `/commit compose and dockerfile fix`
**Output:** two commits, `compose: add local infra and service profile` and `docker: copy all service modules into build stage`, with `.env` and `target/` left unstaged.

## References
- `CLAUDE.md` (hard rules, doc upkeep), `backend/docs/PROJECT-RULES.md`.
