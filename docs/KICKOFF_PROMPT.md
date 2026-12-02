# Kickoff prompt (given to Claude Code by Debra on the first run)

Read CLAUDE.md and docs/SPEC.md in full. I am not watching; follow the
"Unattended run" section of CLAUDE.md.

Setup first:
- This folder is already a clone of my GitHub repository GameFlix, with
  origin set. Do not run git init. Keep any files already here (such as the
  README) and work on branch main.
- Create .env as CLAUDE.md describes. Never display its contents.
- Docker Desktop is running. Use only this project's Compose MySQL (host
  port 3307) for anything that needs a database, including the auth
  integration tests. Do not touch the MySQL servers installed on this Mac.
- Copy ../gameflix-auth-service into auth-service/ without its .git folder,
  .env or application-local.properties. Never modify
  ../gameflix-auth-service. Do not read, copy or change anything in
  ../gameflix; it is an unrelated starter project.

Then work through SPEC section 10, phases 0 to 6, in order. After each
phase: run the tests, check the gate with commands, save the evidence,
write the walkthroughs, update every record and docs/STATUS.md, commit,
and push to origin main. Add an entry to PROMPT_JOURNAL.md recording this
prompt.

Stop only for the reasons CLAUDE.md lists. When you finish or stop, the last
thing you write is docs/STATUS.md: what is done, what failed, what I need
to check in a browser, and your questions for me.
