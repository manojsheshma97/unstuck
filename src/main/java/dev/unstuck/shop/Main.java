package dev.unstuck.shop;

/** Starts one program of the shop. */
public class Main {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "orders" -> new Orders().start();
            case "payments" -> new Payments().start();
            case "shipping" -> new Shipping().start();
            case "bank" -> new Bank().start();
            default -> throw new IllegalArgumentException(args[0]);
        }
    }
}
