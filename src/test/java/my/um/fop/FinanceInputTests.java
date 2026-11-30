package my.um.fop;

import my.um.fop.exception.EntityNotFoundException;
import my.um.fop.model.Budget;
import my.um.fop.repository.LedgerState;
import my.um.fop.util.FinanceInput;

final class FinanceInputTests {
    private FinanceInputTests() {}

    static void run() {
        FinanceInput input = new FinanceInput("{\"id\":42,\"name\":true,\"category\":false,\"description\":null,"
            + "\"amount\":12.50,\"balance\":\"25.00\",\"monthlyLimit\":100,\"alertThresholdPct\":75}");
        for (String field : new String[] { "id", "name", "category" }) {
            try {
                input.get(field);
                throw new AssertionError("Accepted a non-string " + field);
            } catch (IllegalArgumentException expected) {
                assert expected.getMessage().contains(field);
            }
        }
        assert "12.50".equals(input.get("amount"));
        assert "25.00".equals(input.get("balance"));
        assert "100".equals(input.get("monthlyLimit"));
        assert "75".equals(input.get("alertThresholdPct"));
        assert input.get("description") == null;

        LedgerState ledger = new LedgerState();
        Budget existing = new Budget("existing", "Food", "100", "80", "2026-11");
        ledger.putBudget(existing, false);
        try {
            ledger.putBudget(new Budget("absent", "Food", "50", "80", "2026-11"), true);
            throw new AssertionError("Updated a missing budget.");
        } catch (EntityNotFoundException expected) {
            assert expected.status == 404;
            assert ledger.budgets.size() == 1 && ledger.budgets.require("existing") == existing;
        }
    }
}
