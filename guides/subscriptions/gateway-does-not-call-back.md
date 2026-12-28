# A payment stays in the state "waiting"
The gateway was asked for the money, but it never called back. The customer may have paid all the same.
Never let the customer pay again before asking the gateway.
What helps: check_with_gateway. If the gateway knows no payment, the state becomes not_paid, and then ask_again is safe.
