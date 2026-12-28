# Unstuck: notes for AI coding agents

Finds out why a subscription or an order is stuck between programs, and fixes it safely. Java, Spring Boot, PostgreSQL, Kafka, a local AI model with Ollama, plain JavaScript.

## Commands
- `./start.sh` starts the subscription business, `./start.sh shop` the online shop. Unstuck watches one at a time. `./stop.sh` stops everything and deletes nothing.
- Pages: 8200 (Unstuck), 8220 (break the subscriptions), 8210 (break the shop). The programs use 8221 to 8224 and 8211 to 8214.
- `mvn test` runs the quick tests. `mvn test -Dskipped= -Dgroups=live` breaks the running business and checks the safety of the fixes (`LiveSubscriptionsTest`, `LiveTest` for the shop). Do not run it while the local AI is in memory.
- `./start.sh speed` measures the speed with up to a million subscriptions and writes `static/speed-subscriptions.json` (about 2 minutes, starts the business afresh). For the shop: `./start.sh shop speed`.
- `./start.sh study` measures again and writes `static/study-subscriptions.json` (about 3 hours). For the shop: `./start.sh shop study`. Until subscriptions are measured, the Developer page shows the results of the shop and says so. Never type a number into the Developer page. Keep the Mac awake with the lid open: a sleeping Mac spoils the times and answers.

## Where things are (`src/main/java/dev/unstuck/`)
- `subscriptions/`: the programs that fail: `Checkout`, `Payments`, `Access`, and `Gateway`, the other company. `shop/`: `Orders`, `Payments`, `Shipping`, `Bank`. `service/Service` is below them all.
- `runner/`: starts a business, brings customers and breaks it (`SubscriptionBreaks`, `ShopBreaks`, with `Breaks` below them).
- `app/`: Unstuck. `Eyes` (reads), `Rules`, `Investigator` (the AI), `Fixes` (the only part that changes anything), `Cases`, `Trust` (what may run by itself), `Notebook` (every decision), `Api`, `Study` and `Speed` (the measurements).
- `subscriptions.yml`, `shop.yml`: everything Unstuck knows about a business. `guides/<business>/`: what the company wrote down.
- `src/main/resources/static/`: the pages. `flow.js` draws where it went wrong, from the place in the answer and how far the order came.

## Rules
- `app/` never uses code from `subscriptions/`, `shop/`, `service/` or `runner/`, and never reads what was broken. A test checks it.
- Only `Fixes` may change the business. Every fix has checks, they are made again just before it runs, and what cannot be checked is not safe.
- Nothing found by the AI and nothing that moves money may ever run by itself (`Trust`). Do not add a setting for it.
- Tests and the study use their own notebook (`unstuck.notebook`), so the log of the user stays clean. The live tests start the business afresh: save what the user is looking at first.
- What worked before (`Notebook.worked`) is only a suggestion: all checks must be true, a person decides, and one "no" or failure forgets it. The study does not use it.
- Many orders: one goes first, the rest follow only if it worked (`Cases.carefully`). Every fix is written down before it runs.
- Never read every order for a page. `Eyes.groups` reads the unfinished ones, and `Eyes.full` everything, rarely.
- The AI only reads. The database role `looker` guarantees it, not the prompt.
- Anything about subscriptions, orders, payments or parcels belongs into the `.yml` of the business, not into the Java or JavaScript of Unstuck.
- The two businesses have their own database, folder in `run/`, notebook and names for reading messages. Keep it so.
- A change to the text the AI gets (`Investigator`, the `.yml`, `guides/`) makes the measured results of that business invalid.
- Failures in `Breaks` are known (a rule or guide exists), practice (none exists, but they were used to improve the AI) or exam. Never improve anything because of an exam failure, and never write a rule, guide or prompt text for one. After a change to the AI the old exam is used up: call it practice and write new exam failures first.
- Failures must really happen. No program may pretend to fail.
- Keep the pages calm: one short answer first, the rest behind a click. Apple's design style, light and dark, 375px wide, 44px touch targets.

## Publishing
- Everything here was written for this project. Never copy code, names, texts, data or screens from anywhere else into it.
- `hooks/pre-push` refuses a push until the owner has created the file `OK_TO_PUBLISH`. Never create it yourself.
- After cloning, run `git config core.hooksPath hooks`.
