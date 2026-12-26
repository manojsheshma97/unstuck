# A payment stays in the state "asking"
The bank was asked for the money, but no answer was recorded. The log of payments says "the bank did not answer".
The bank may still have taken the money. Never charge again before asking the bank.
What helps: check_with_bank. If the bank has no charge, the state becomes not_taken, and then charge_again is safe.
