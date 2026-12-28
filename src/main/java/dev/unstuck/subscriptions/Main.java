package dev.unstuck.subscriptions;

/** Starts one program of the subscription business. */
public class Main {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "checkout" -> new Checkout().start();
            case "payments" -> new Payments().start();
            case "access" -> new Access().start();
            case "gateway" -> new Gateway().start();
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
