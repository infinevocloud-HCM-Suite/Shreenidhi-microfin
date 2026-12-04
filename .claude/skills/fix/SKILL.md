---
name: fix
description: Fix failures reported by /test for a ticket, re-run tests, and loop at most 3 times; after that, stop and give a root-cause analysis instead of guessing. Use when /test reports failures or the user runs /fix T-xx.
model: sonnet
---

# /fix T-xx

Loop counter = number of `## Fix loop N` headings in `docs/features/T-xx-*/test-report.md`. **Max 3 loops.**

## Each loop
1. Read the failure and the code under test. Find the cause before editing; no shotgun changes.
2. Decide which side is wrong:
   - **Code wrong vs spec** → fix the code (commit `T-xx: fix — <what>`).
   - **Test wrong vs spec** → fix the test and say so explicitly.
   - **Spec wrong or unclear** → stop and ask the user. Don't silently change behaviour.
   - **Environment** (Docker down, port busy) → report it; don't change code.
3. Re-run via `/test T-xx`.
4. Append `## Fix loop N — <date>`: cause → change → result.

## After loop 3 with failures left: STOP
Give a root-cause analysis: symptom, evidence (`file:line`, log lines), likely cause, what was tried, whether it
also fails on `origin/develop`, and options with your recommendation.

Never weaken or delete a test to make it pass unless the spec says the test is wrong.
