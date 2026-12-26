# Shipping repeats the same message again and again
Its log says "cannot handle message" many times for one message, and more and more messages wait.
If the text of the message is broken, skip_message sets it aside and the rest goes on.
If the text is fine, skipping does not help: something else stops shipping, and its log says what.
