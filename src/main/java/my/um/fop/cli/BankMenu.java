package my.um.fop.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Scanner;
import my.um.fop.exception.FinanceException;
import my.um.fop.model.Account;
import my.um.fop.service.LedgerService;
import my.um.fop.util.FinanceInput;
import my.um.fop.util.Json;

/**
 * Top-level role menu of the Scanner text interface. It runs in the same JVM as the HTTP server and
 * talks to the same {@link LedgerService}, so a change made here shows up in the web GUI and vice versa.
 * It also holds the input helpers shared by {@link CustomerMenu} and {@link OfficerMenu}.
 */
public class BankMenu {
    /** Thrown by the input helpers when standard input ends; caught only in {@link #run()}. */
    public static class InputEnded extends RuntimeException {
        private static final long serialVersionUID = 1L;

        /** Creates the end-of-input signal. */
        public InputEnded() {
            super("Input ended.");
        }
    }

    /** One menu action that may fail with an I/O error; run through {@link #attempt(Action)}. */
    public interface Action {
        /**
         * Performs the action.
         *
         * @throws IOException when the ledger cannot be read or saved
         */
        void run() throws IOException;
    }

    private final Scanner in;
    private final LedgerService ledger;
    private final String officerToken;

    /**
     * Creates the menu.
     *
     * @param in           the one Scanner on standard input shared by all menus
     * @param ledger       the ledger shared with the HTTP server
     * @param officerToken the token a bank officer must enter to open the officer menu
     */
    public BankMenu(Scanner in, LedgerService ledger, String officerToken) {
        this.in = in;
        this.ledger = ledger;
        this.officerToken = officerToken;
    }

    /** The shared ledger service. */
    public LedgerService ledger() {
        return ledger;
    }

    /** Runs the role menu until the user picks Exit or standard input ends. */
    public void run() {
        try {
            while (true) {
                System.out.println();
                System.out.println("=== FOP Mock Bank ===");
                System.out.println("1. Customer");
                System.out.println("2. Bank officer");
                System.out.println("0. Exit");
                int choice = readInt("Choice: ", 0, 2);
                if (choice == 0) {
                    System.out.println("Goodbye.");
                    return;
                }
                if (choice == 1) {
                    new CustomerMenu(this).run();
                } else if (officerLogin()) {
                    new OfficerMenu(this).run();
                }
            }
        } catch (InputEnded ex) {
            System.out.println();
            System.out.println("Input ended. Goodbye.");
        }
    }

    /** Asks for the officer token, up to three attempts; returns true when it matches. */
    private boolean officerLogin() {
        byte[] expected = officerToken == null ? new byte[0] : officerToken.getBytes(StandardCharsets.UTF_8);
        for (int attempt = 1; attempt <= 3; attempt++) {
            String given = readToken("Officer token: ");
            if (officerToken != null && MessageDigest.isEqual(expected, given.getBytes(StandardCharsets.UTF_8))) {
                return true;
            }
            System.out.println("Wrong token (" + attempt + "/3).");
        }
        System.out.println("Too many failed attempts. Returning to the role menu.");
        return false;
    }

    /** Reads the token without echo when a console is attached; otherwise reads a Scanner line (piped input). */
    private String readToken(String prompt) {
        java.io.Console console = System.console();
        if (console == null) {
            return readLine(prompt);
        }
        char[] typed = console.readPassword("%s", prompt);
        if (typed == null) {
            throw new InputEnded();
        }
        String text = new String(typed).trim();
        for (int i = 0; i < typed.length; i++) {
            typed[i] = ' ';
        }
        return text;
    }

    /** Reads the next line, or throws {@link InputEnded} at end of input. */
    private String nextLine() {
        if (!in.hasNextLine()) {
            throw new InputEnded();
        }
        return in.nextLine();
    }

    /** Asks until a whole number between min and max (inclusive) is entered. */
    public int readInt(String prompt, int min, int max) {
        while (true) {
            System.out.print(prompt);
            String text = nextLine().trim();
            try {
                int value = Integer.parseInt(text);
                if (value >= min && value <= max) {
                    return value;
                }
            } catch (NumberFormatException ex) {
                // fall through and ask again
            }
            System.out.println("Please enter a number between " + min + " and " + max + ".");
        }
    }

    /** Asks until a non-blank line is entered and returns it trimmed. */
    public String readLine(String prompt) {
        while (true) {
            System.out.print(prompt);
            String text = nextLine().trim();
            if (!text.isEmpty()) {
                return text;
            }
            System.out.println("Input cannot be blank.");
        }
    }

    /** Reads one line; a blank answer is returned as null. */
    public String readOptional(String prompt) {
        System.out.print(prompt);
        String text = nextLine().trim();
        return text.isEmpty() ? null : text;
    }

    /** Asks until an amount such as 12 or 12.50 (at most two decimals) is entered. */
    public String readMoney(String prompt) {
        while (true) {
            System.out.print(prompt);
            String text = nextLine().trim();
            if (text.matches("[0-9]+(\\.[0-9]{1,2})?")) {
                return text;
            }
            System.out.println("Enter an amount like 25 or 25.50.");
        }
    }

    /** Asks for an amount like {@link #readMoney}; a blank answer is returned as null. */
    public String readOptionalMoney(String prompt) {
        while (true) {
            String text = readOptional(prompt);
            if (text == null || text.matches("[0-9]+(\\.[0-9]{1,2})?")) {
                return text;
            }
            System.out.println("Enter an amount like 25 or 25.50, or leave it blank.");
        }
    }

    /** Asks until a month in YYYY-MM form is entered. */
    public String readMonth(String prompt) {
        while (true) {
            System.out.print(prompt);
            String text = nextLine().trim();
            if (text.matches("[0-9]{4}-(0[1-9]|1[0-2])")) {
                return text;
            }
            System.out.println("Enter a month as YYYY-MM, for example 2026-12.");
        }
    }

    /** Asks for a date as YYYY-MM-DD; a blank answer means today. */
    public String readDate(String prompt) {
        while (true) {
            System.out.print(prompt);
            String text = nextLine().trim();
            if (text.isEmpty()) {
                return LocalDate.now().toString();
            }
            try {
                return LocalDate.parse(text).toString();
            } catch (DateTimeException ex) {
                System.out.println("Enter a date as YYYY-MM-DD, or leave it blank for today.");
            }
        }
    }

    /** Asks a y/n question; anything starting with y or Y is yes. */
    public boolean readYesNo(String prompt) {
        while (true) {
            String text = readLine(prompt).toLowerCase();
            if (text.startsWith("y")) {
                return true;
            }
            if (text.startsWith("n")) {
                return false;
            }
            System.out.println("Please answer y or n.");
        }
    }

    /**
     * Asks the user to choose one of the given options by number.
     *
     * @return the chosen option text
     */
    public String readChoice(String prompt, String[] options) {
        for (int i = 0; i < options.length; i++) {
            System.out.println("  " + (i + 1) + ". " + options[i]);
        }
        return options[readInt(prompt, 1, options.length) - 1];
    }

    /** Runs an action and prints a one-line error instead of crashing when the ledger rejects it. */
    public void attempt(Action action) {
        try {
            action.run();
        } catch (FinanceException | IllegalArgumentException | DateTimeException | IOException ex) {
            System.out.println("Error (" + ex.getClass().getSimpleName() + "): " + ex.getMessage());
        }
    }

    /** Builds ledger input from key/value pairs; pairs whose value is null are left out. */
    public FinanceInput fields(String... pairs) {
        return new FinanceInput(object(pairs, -1));
    }

    /** Like {@link #fields(String...)} and adds {@code allowOverBudget} as a JSON boolean. */
    public FinanceInput fieldsOverBudget(boolean allowOverBudget, String... pairs) {
        return new FinanceInput(object(pairs, allowOverBudget ? 1 : 0));
    }

    private static String object(String[] pairs, int override) {
        StringBuilder json = new StringBuilder("{");
        boolean first = true;
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (pairs[i + 1] == null) {
                continue;
            }
            if (!first) {
                json.append(',');
            }
            first = false;
            json.append(Json.quote(pairs[i])).append(':').append(Json.quote(pairs[i + 1]));
        }
        if (override >= 0) {
            if (!first) {
                json.append(',');
            }
            json.append("\"allowOverBudget\":").append(override == 1 ? "true" : "false");
        }
        return json.append('}').toString();
    }

    /** Prints a numbered table of accounts, or "(none)". */
    public void printAccounts(Account[] accounts) {
        if (accounts.length == 0) {
            System.out.println("(none)");
            return;
        }
        for (int i = 0; i < accounts.length; i++) {
            Account a = accounts[i];
            System.out.println((i + 1) + ". " + a.id + " | " + a.getRecordType() + " | " + a.name
                + " | RM " + a.balance().toPlainString());
        }
    }

    /**
     * Shows the accounts and asks the user to pick one by number.
     *
     * @return the chosen account ID, or null when there are no accounts
     * @throws IOException when the ledger cannot be read
     */
    public String pickAccount(String prompt) throws IOException {
        Account[] accounts = ledger.accountList();
        if (accounts.length == 0) {
            System.out.println("(none) - open an account first.");
            return null;
        }
        printAccounts(accounts);
        return accounts[readInt(prompt, 1, accounts.length) - 1].id;
    }
}
