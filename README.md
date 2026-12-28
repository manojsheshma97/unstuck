# Unstuck

An order was placed, the customer paid, and then nothing happened. Unstuck finds out why, and fixes it safely.

It comes with a small online shop made of separate programs, a database and real messages. You break the shop in any way you like. Unstuck has to find the cause itself.

![Architecture](src/main/resources/static/architecture.svg)

## How it works

1. **Find.** It notices orders that stopped, and groups those that stopped at the same point.
2. **Rules.** Known problems are explained at once, without AI.
3. **AI investigator.** For the rest, an AI chooses what to look at: logs, data, messages, settings, locks, the bank. It can only read.
4. **Check in code.** An answer needs proof from the AI's own steps, and a fix whose safety checks are all true. Otherwise it goes back.
5. **A person decides.** The page shows every fix that was weighed and what blocks the others. A person approves or says no, and both are kept with the reason. A safe fix can earn the right to run by itself, see below.
6. **Prove it.** All checks are made again, the fix runs, and the order is read again to see whether it ended well.

The hard part is money. When the bank answers too late, the money may be gone although nobody knows it. Retrying then charges the customer twice. Unstuck asks the bank first.

## Who decides

Repairing by itself is useful, but it has to be earned:

- Only a fix whose cause was found by a rule can run by itself. What the AI found always needs a person, and so does everything that moves money.
- People must approve a fix three times in a row, and it must work each time. Then a person may allow it on the Decisions page.
- One failure, or one "no" from a person, takes the right away.
- With more than 10 orders stuck at once, or after 20 automatic fixes in an hour, it stops and asks. Then something bigger is wrong.
- All safety checks are made again each time, exactly as for a person. One button pauses everything.

The limits are in `shop.yml`. The measurements below were made without automatic fixes.

## Results

The shop was really broken 17 times, and each way of working had to repair it. Every suggestion was approved at once, so a wrong one counts in full.

| Way of working | Known failures | Practice failures | New failures | Orders harmed |
|---|---|---|---|---|
| **Unstuck: rules, then AI** | 5 of 5 | 6 of 7 | **4 of 5** | **0** |
| The same AI, one look | not tried | not tried | 2 of 5 | 0 of 5 |
| Rules only | 4 of 5 | 0 of 7 | 0 of 5 | 0 |
| Retry everything | 1 of 5 | 1 of 7 | 0 of 5 | 10 |

Known failures have a rule or a guide. Practice failures have none, but were used while improving the AI. New failures were written after that, and the AI met each of them once.

What the numbers do not show:

- **They are small.** Every failure was tried once, and the same person designed the failures and the tool.
- **One miss was close.** For the strict table, Unstuck and the one look both named the rule that refused the payment, but gave the wrong place.
- **One success was half right.** For the lost updates, Unstuck named the database, but blamed a lock where the cause was a trigger.
- **Advice for a person is not checked by code.** Once the AI saw a missing right, but named the wrong database user to give it to.
- **It is slow on a laptop.** A new failure took about five minutes with `gemma4:12b` on a Mac with 16 GB of memory.

## Start it

You need Java 21 or newer, Maven, Docker, and [Ollama](https://ollama.com) with a model that can use tools: `ollama pull gemma4:12b`. The model needs about 9 GB of memory. With 16 GB in the computer, close other programs and keep about 20 GB of disk free, because macOS moves memory to the disk. Without Ollama the rules still work.

```bash
./start.sh
```

- http://localhost:8200 is Unstuck.
- http://localhost:8210 is the page to break the shop. **Surprise me** breaks something without telling you what. You can also crash programs, change settings and change any data.

`./stop.sh` stops everything and deletes nothing.

## Test it

```bash
mvn test
```

With everything started, this breaks the shop and checks that no unsafe fix gets through:

```bash
mvn test -Dskipped= -Dgroups=live
```

## Use it for something else

`shop.yml` describes the shop: its programs, how an order travels, the fixes and what must be true for each. The Java code of Unstuck knows nothing about orders or payments. Another system needs another file. That was not tried yet.

## Before publishing

A push is refused until two things are done:

1. The owner has checked their work contract for rules about side projects, and then runs `touch OK_TO_PUBLISH`.
2. `./hooks/words` finds no private words. They are listed in `private-words.txt`, which stays on this computer.

After cloning, turn the check on with `git config core.hooksPath hooks`.
