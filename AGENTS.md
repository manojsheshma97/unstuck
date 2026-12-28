# Unstuck: notes for AI coding agents

Finds out why an order is stuck between programs, and fixes it safely. Java, Spring Boot, PostgreSQL, Kafka, a local AI model with Ollama, plain JavaScript.

## Commands
- `./start.sh` starts everything, `./stop.sh` stops it and deletes nothing. Pages: 8200 (Unstuck), 8210 (break the shop).
- `mvn test` runs the quick tests. `mvn test -Dskipped= -Dgroups=live` breaks the running shop and checks the safety of the fixes.
- `./start.sh speed` measures the speed with up to a million orders and writes `static/speed.json` (about 2 minutes, starts the shop afresh).
- `./start.sh study` measures again and writes `static/study.json`. Never type a number into the Developer page. Keep the Mac awake with the lid open: a sleeping Mac spoils the times and answers.

## Where things are (`src/main/java/dev/unstuck/`)
- `shop/`: the programs that fail: `Orders`, `Payments`, `Shipping`, `Bank`, with `Service` below them.
- `runner/`: starts the shop, brings customers and breaks it (`Breaks`).
- `app/`: Unstuck. `Eyes` (reads), `Rules`, `Investigator` (the AI), `Fixes` (the only part that changes anything), `Cases`, `Trust` (what may run by itself), `Notebook` (every decision), `Api`, `Study` and `Speed` (the measurements).
- `shop.yml`: everything Unstuck knows about the shop. `guides/`: what the company wrote down.

## Rules
- `app/` never uses code from `shop/` or `runner/`, and never reads what was broken. A test checks it.
- Only `Fixes` may change the shop. Every fix has checks, they are made again just before it runs, and what cannot be checked is not safe.
- Nothing found by the AI and nothing that moves money may ever run by itself (`Trust`). Do not add a setting for it.
- Tests and the study use their own notebook (`unstuck.notebook`), so the log of the user stays clean. The live tests start the shop afresh: save orders the user is looking at first.
- What worked before (`Notebook.worked`) is only a suggestion: all checks must be true, a person decides, and one "no" or failure forgets it. The study does not use it.
- Many orders: one goes first, the rest follow only if it worked (`Cases.carefully`). Every fix is written down before it runs.
- Never read every order for a page. `Eyes.groups` reads the unfinished ones, and `Eyes.full` everything, rarely.
- The AI only reads. The database role `looker` guarantees it, not the prompt.
- Anything about orders, payments or parcels belongs into `shop.yml`, not into Java.
- Failures in `Breaks` are known (a rule or guide exists), practice (none exists, but they were used to improve the AI) or exam. Never improve anything because of an exam failure, and never write a rule, guide or prompt text for one. After a change to the AI the old exam is used up: call it practice and write new exam failures first.
- Failures must really happen. Nothing in `shop/` may pretend to fail.
- Keep the pages calm: one short answer first, the rest behind a click. Apple's design style, light and dark, 375px wide, 44px touch targets.

## Publishing
- Everything here was written for this project. Never copy code, names, texts, data or screens from anywhere else into it.
- `hooks/pre-push` refuses a push until the owner has created the file `OK_TO_PUBLISH`. Never create it yourself.
- After cloning, run `git config core.hooksPath hooks`.
