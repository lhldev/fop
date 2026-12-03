package my.um.fop.cli;

import java.io.IOException;
import my.um.fop.model.Loan;
import my.um.fop.service.LedgerService;

/**
 * Text menu for the bank officer role: loan decisions, monthly savings interest and data maintenance.
 * Reached only after the officer token has been accepted by {@link BankMenu}.
 */
public class OfficerMenu {
    private final BankMenu menu;
    private final LedgerService ledger;

    /**
     * Creates the officer menu.
     *
     * @param menu the role menu that supplies the ledger and the input helpers
     */
    public OfficerMenu(BankMenu menu) {
        this.menu = menu;
        this.ledger = menu.ledger();
    }

    /** Runs the officer menu until the user picks 0 (Back). */
    public void run() {
        while (true) {
            System.out.println();
            System.out.println("=== Bank Officer Menu ===");
            System.out.println("1. Pending loans");
            System.out.println("2. Approve loan");
            System.out.println("3. Reject loan");
            System.out.println("4. Credit monthly savings interest");
            System.out.println("5. All accounts");
            System.out.println("6. Reload data from files");
            System.out.println("7. Persistence status");
            System.out.println("0. Back");
            int choice = menu.readInt("Choice: ", 0, 7);
            switch (choice) {
                case 0 -> {
                    return;
                }
                case 1 -> menu.attempt(this::pendingLoans);
                case 2 -> menu.attempt(() -> decide("approveLoan", "approved"));
                case 3 -> menu.attempt(() -> decide("rejectLoan", "rejected"));
                case 4 -> menu.attempt(this::interest);
                case 5 -> menu.attempt(() -> menu.printAccounts(ledger.accountList()));
                case 6 -> menu.attempt(() -> System.out.println(ledger.reload()));
                case 7 -> menu.attempt(() -> System.out.println(ledger.status()));
                default -> System.out.println("Unknown choice.");
            }
        }
    }

    /** Prints the pending loans numbered and returns them in a new exact-size array. */
    private Loan[] showPending() throws IOException {
        Loan[] all = ledger.loanList();
        Loan[] pending = new Loan[all.length];
        int count = 0;
        for (int i = 0; i < all.length; i++) {
            if (all[i].isPending()) {
                pending[count] = all[i];
                count++;
                System.out.println(count + ". " + CustomerMenu.describe(all[i]));
            }
        }
        if (count == 0) {
            System.out.println("(none)");
        }
        Loan[] exact = new Loan[count];
        for (int i = 0; i < count; i++) {
            exact[i] = pending[i];
        }
        return exact;
    }

    /** Menu 1: prints the pending loans from {@code loanList()}. */
    private void pendingLoans() throws IOException {
        showPending();
    }

    /** Approves or rejects one pending loan chosen by number. */
    private void decide(String operation, String word) throws IOException {
        Loan[] pending = showPending();
        if (pending.length == 0) {
            return;
        }
        Loan loan = pending[menu.readInt("Loan number: ", 1, pending.length) - 1];
        if ("approveLoan".equals(operation)) {
            ledger.edit(operation, loan.id, menu.fields());
        } else {
            ledger.edit(operation, loan.id, null);
        }
        System.out.println("Loan " + loan.id + " " + word + ".");
    }

    /** Menu 4: asks a month; calls {@code monthlyInterest}. */
    private void interest() throws IOException {
        String month = menu.readMonth("Month to credit (YYYY-MM): ");
        ledger.edit("monthlyInterest", null, menu.fields("month", month));
        System.out.println("Savings interest credited for " + month + ".");
    }
}
