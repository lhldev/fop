package my.um.fop.cli;

/**
 * Text menu for the bank officer role. Offers account and loan
 * administration actions through the shared {@link BankMenu} helpers.
 */
public class OfficerMenu {

    private final BankMenu menu;

    /**
     * Creates an officer menu bound to the shared bank menu.
     *
     * @param menu the shared menu providing services and input helpers
     */
    public OfficerMenu(BankMenu menu) {
        this.menu = menu;
    }

    /** Runs the officer menu loop until the user chooses 0 (Back). */
    public void run() {
        while (true) {
            System.out.println();
            System.out.println("=== Bank Officer Menu ===");
            System.out.println("1. List all accounts");
            System.out.println("2. List pending loans");
            System.out.println("3. Approve loan");
            System.out.println("4. Reject loan");
            System.out.println("5. Apply monthly interest");
            System.out.println("0. Back");
            int choice = menu.readInt("Choice: ", 0, 5);
            if (choice == 0) {
                return;
            }
            switch (choice) {
                case 1 -> listAccounts();
                case 2 -> listPendingLoans();
                case 3 -> approveLoan();
                case 4 -> rejectLoan();
                case 5 -> applyMonthlyInterest();
                default -> System.out.println("Unknown choice.");
            }
        }
    }

    /** Lists all accounts in the bank. */
    private void listAccounts() {
        try {
            menu.printAccounts(menu.getAccounts().getAccounts());
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Lists all loans that are still pending approval. */
    private void listPendingLoans() {
        try {
            menu.printLoans(menu.getLoans().getLoansByStatus("PENDING"));
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Approves a pending loan. */
    private void approveLoan() {
        try {
            String loanId = menu.readLine("Loan id: ");
            menu.getLoans().approveLoan(loanId);
            System.out.println("Loan " + loanId + " approved.");
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Rejects a pending loan. */
    private void rejectLoan() {
        try {
            String loanId = menu.readLine("Loan id: ");
            menu.getLoans().rejectLoan(loanId);
            System.out.println("Loan " + loanId + " rejected.");
        } catch (Exception e) {
            menu.printError(e);
        }
    }

    /** Applies monthly interest to all eligible accounts for a month. */
    private void applyMonthlyInterest() {
        try {
            String month = menu.readLine("Month (YYYY-MM): ");
            int credited = menu.getLoans().applyMonthlyInterest(month);
            System.out.println("Monthly interest applied for " + month + ": "
                    + credited + " account(s) credited.");
        } catch (Exception e) {
            menu.printError(e);
        }
    }
}
