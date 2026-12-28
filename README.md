# Unstuck

A customer paid for a subscription, and then nothing happened. Unstuck finds out why, and fixes it safely.

Money often gets stuck between two companies: the payment gateway took it, but its message never arrived, so the customer paid and has no access. Unstuck comes with a small subscription business where this really happens. It is made of separate programs, a database, real messages, and a simulated payment gateway that reports back with signed messages (webhooks). You break the business in any way you like. Unstuck has to find the cause itself.

A second business, an online shop, shows that Unstuck is not tied to subscriptions.

![Architecture](src/main/resources/static/architecture-subscriptions.svg)

## How it works

1. **Find.** It notices subscriptions that stopped, and groups those that stopped at the same point.
2. **Rules and memory.** Known problems are explained at once, without AI. When they stop where a fix has worked before, that fix is offered again, but only while all its checks are true.
3. **AI investigator.** For the rest, an AI chooses what to look at: logs, data, messages, settings, locks, the gateway. It can only read.
4. **Check in code.** An answer needs proof from the AI's own steps, and a fix whose safety checks are all true. Otherwise it goes back.
5. **A person decides.** The page shows every fix that was weighed and what blocks the others. A person approves or says no, and both are kept with the reason. A safe fix can earn the right to run by itself, see below.
6. **Prove it.** All checks are made again, the fix runs, and the subscription is read again to see whether it ended well. With many, one goes first and the rest follow only if it worked.

The page lists what is stuck on the left. On the right, a picture shows how far the chosen one came and where it went wrong, with the cause and the fix below it. You can also look up any subscription by its number and read what every program, message and the gateway say about it. That needs no AI.

The hard part is money. When the gateway's message is lost, the money may be taken although nobody knows it. Retrying then charges the customer twice. Unstuck asks the gateway first.

## Who decides

Repairing by itself is useful, but it has to be earned:

- Only a fix whose cause was found by a rule can run by itself. What the AI found always needs a person, and so does everything that moves money.
- People must approve a fix three times in a row, and it must work each time. Then a person may allow it on the Decisions page.
- One failure, or one "no" from a person, takes the right away.
- With more than 10 stuck at once, or after 20 automatic fixes in an hour, it stops and asks. Then something bigger is wrong.
- All safety checks are made again each time, exactly as for a person. One button pauses everything.

The limits are in `subscriptions.yml`. The measurements below were made without automatic fixes.

## Results

**These results are from the online shop.** The AI has not been measured on the subscription business yet. There, tests cause 17 failures for real and check which fixes are allowed. For 14 of them only the right fix is. The other 3 need a person, and no fix is allowed.

The shop was really broken 17 times, and each way of working had to repair it. Every suggestion was approved at once, so a wrong one counts in full.

| Way of working | Known failures | Practice failures | New failures | Orders harmed |
|---|---|---|---|---|
| **Unstuck: rules, then AI** | 5 of 5 | 6 of 7 | **4 of 5** | **0** |
| The same AI, one look | not tried | not tried | 2 of 5 | 0 of 5 |
| Rules only | 4 of 5 | 0 of 7 | 0 of 5 | 0 |
| Retry everything | 1 of 5 | 1 of 7 | 0 of 5 | 10 |

Known failures have a rule or a guide. Practice failures have none, but were used while improving the AI. New failures were kept aside and never used to improve the AI, which met each of them once, in the final test.

What the numbers do not show:

- **They are small.** Every failure was tried once, and the same person designed the failures and the tool.
- **One miss was close.** For the strict table, Unstuck and the one look both named the rule that refused the payment, but gave the wrong place.
- **One success was half right.** For the lost updates, Unstuck named the database, but blamed a lock where the cause was a trigger.
- **Advice for a person is not checked by code.** Once the AI saw a missing right, but named the wrong database user to give it to.
- **It is slow on a laptop.** A new failure took about five minutes with `gemma4:12b` on a Mac with 16 GB of memory.

## Speed

Measured on the subscription business, on a Mac with 16 GB of memory. 100 subscriptions were stuck each time, and the times are medians.

| Subscriptions | Unstuck finds the stuck ones in | Reading every one takes |
|---|---|---|
| 1,000 | 1.0 ms | 5.6 ms |
| 10,000 | 1.5 ms | 7.8 ms |
| 100,000 | 0.9 ms | 44 ms |
| 1,000,000 | 1.2 ms | 3,045 ms |

- **Repairing.** One approval repaired 500 of 500 subscriptions in 11.42 seconds. A second person approved the same ones at the same moment and was refused. Harmed: 0.
- **Many people.** With 50 people asking without a pause, 95% of the pages came within 4.98 ms. They share one look at the business each second.
- **Finding.** It reads only subscriptions that are not finished or moved lately. Now and then it reads all of them, in the background, to find changes made by hand.
- **Crashes.** Every fix is written down before it runs. If Unstuck stops in the middle, the log says so.

`./start.sh speed` measures this again. It starts the business afresh, so the subscriptions in it are gone afterwards. `./start.sh shop speed` measures the shop.

## Start it

You need Java 21 or newer, Maven, Docker, and [Ollama](https://ollama.com) with a model that can use tools: `ollama pull gemma4:12b`. The model needs about 9 GB of memory. With 16 GB in the computer, close other programs and keep about 20 GB of disk free, because macOS moves memory to the disk. Without Ollama the rules still work.

```bash
./start.sh
```

- http://localhost:8200 is Unstuck.
- http://localhost:8220 is the page to break the business. **Surprise me** breaks something without telling you what. You can also crash programs, change settings and change any data.

`./start.sh shop` starts the online shop instead, and its page to break it is http://localhost:8210. Unstuck watches one business at a time, so run `./stop.sh` before changing.

`./stop.sh` stops everything and deletes nothing.

## Test it

```bash
mvn test
```

With everything started, this breaks the running business and checks that no unsafe fix gets through:

```bash
mvn test -Dskipped= -Dgroups=live
```

It starts the business afresh, so what is in it is gone afterwards. The tests of the business that is not running are skipped.

## Use it for something else

One file describes a business: its programs, how an order travels, the fixes and what must be true for each. `subscriptions.yml` and `shop.yml` are the two examples, and what each company wrote down is in `guides/`. The Java code of Unstuck knows nothing about subscriptions, orders or payments.

## Checks before a push

After cloning, run `git config core.hooksPath hooks`. A push then needs a file named `OK_TO_PUBLISH`, and `./hooks/words` must find none of the words in `private-words.txt`. Both files stay on your computer.
