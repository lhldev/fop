package my.um.fop.service;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.nio.charset.StandardCharsets;
import my.um.fop.model.Account;
import my.um.fop.model.Budget;
import my.um.fop.model.Loan;
import my.um.fop.model.Payee;
import my.um.fop.model.Transaction;
import my.um.fop.repository.LedgerState;
import static my.um.fop.util.Json.quote;

/**
 * Persona demo fixtures for the Campus Ledger harness. Each persona is a fixed template of
 * accounts, transactions, budgets, loans and payees defined as plain Java arrays; activating a
 * persona materialises its data files into an isolated directory (never the operator's own
 * data/ directory), following the same FOP_DATA_DIR isolation as docs/demo/Start-Demo.ps1.
 *
 * All four personas deliberately exercise different subsystems of the harness so a viva
 * demonstration can pick the persona that best shows the feature under review:
 * student (anomaly badges, all three account polymorphic types), shopee-seller (over-budget
 * red gauges, DuitNow payouts), freelancer (irregular income cashflow, LHDN tax-saving
 * category) and investor (stablecoin brokerage funding).
 */
public final class DemoTemplateService {
    private final File personasRoot;

    /** Template data version; a materialised folder with an older version rebuilds on activation. */
    public static final String TEMPLATE_VERSION = "2";

    public DemoTemplateService(File personasRoot) {
        this.personasRoot = personasRoot;
    }

    /** Ids, names and one-line summaries rendered as the persona cards in the GUI. */
    public static final String[][] PERSONAS = {
        {"student", "Student",
            "Allowance and part-time pay, tight Food and Entertainment budgets, and a study loan."},
        {"shopee-seller", "Shopee Seller",
            "Weekly Shopee payouts, supplier restocks and an Ads budget that runs hot."},
        {"freelancer", "Freelancer",
            "Gig income from RM400 to RM3,800 a month, LHDN tax set-asides and an Equipment budget."},
        {"investor", "Investor",
            "Salary funding a USDT brokerage wallet: monthly DCA buys, trading fees and a dip-buy splurge."}
    };

    public File directoryFor(String personaId) {
        return new File(personasRoot, personaId);
    }

    /** JSON payload for GET /api/system/personas: every persona plus whether it is materialised. */
    public String listPersonas() {
        StringBuilder json = new StringBuilder(1024);
        json.append("{\"personas\":[");
        for (int i = 0; i < PERSONAS.length; i++) {
            if (i > 0) json.append(",");
            String id = PERSONAS[i][0];
            json.append("{\"id\":").append(quote(id))
                .append(",\"name\":").append(quote(PERSONAS[i][1]))
                .append(",\"description\":").append(quote(PERSONAS[i][2]))
                .append(",\"materialised\":").append(directoryFor(id).isDirectory())
                .append(",\"accounts\":").append(countLines(id, 0))
                .append(",\"transactions\":").append(countLines(id, 1))
                .append(",\"budgets\":").append(countLines(id, 2))
                .append(",\"loans\":").append(countLines(id, 3))
                .append(",\"payees\":").append(countLines(id, 4))
                .append("}");
        }
        json.append("]}");
        return json.toString();
    }

    /**
     * Materialises a persona when its directory is absent or incomplete (no accounts.txt), or
     * when its .anchor month differs from the current month (fixture months must follow the
     * clock, else budgets/busters land in a past month and never fire). Within a month the
     * persona's demo work survives; at a month change it resets to the shifted template.
     * Returns true when files were written, false when the directory was already current.
     */
    public boolean ensureMaterialised(String personaId) throws IOException {
        File dir = directoryFor(personaId);
        if (dir.isDirectory() && new File(dir, "accounts.txt").isFile()
            && YearMonth.now().toString().equals(readAnchor(dir))
            && TEMPLATE_VERSION.equals(readFirstLine(new File(dir, ".template")))) {
            return false;
        }
        rebuild(personaId);
        return true;
    }

    /**
     * True when the persona's materialised .anchor month differs from the current month (the
     * demo crossed a month boundary while loaded and must be re-shifted). Exposed for
     * LedgerService.activePersonaMonthStale(). A missing anchor counts as stale (rebuild);
     * an unreadable one does not (never wipe demo work on an I/O failure).
     */
    public boolean isStale(String personaId) {
        File dir = directoryFor(personaId);
        if (!dir.isDirectory() || !new File(dir, "accounts.txt").isFile()) return false;
        // A MISSING anchor is stale (the demo must be re-shifted), but an UNREADABLE one is
        // NOT: an I/O failure must never be mistaken for a month change that wipes demo work.
        if (!new File(dir, ".anchor").isFile()) return true;
        String recorded = readAnchor(dir);
        return recorded != null && !YearMonth.now().toString().equals(recorded);
    }

    /** Reads the .anchor month record, or null when it is missing/unreadable. */
    private static String readAnchor(File dir) {
        return readFirstLine(new File(dir, ".anchor"));
    }

    /** Reads the first line of a small marker file, or null when it is missing/unreadable. */
    private static String readFirstLine(File file) {
        if (!file.isFile()) return null;
        try (java.io.BufferedReader in = new java.io.BufferedReader(
                 new java.io.InputStreamReader(new java.io.FileInputStream(file), StandardCharsets.UTF_8))) {
            String line = in.readLine();
            return line == null ? null : line.trim();
        } catch (IOException ex) {
            return null;
        }
    }

    /**
     * Rebuilds a persona into its isolated directory from scratch: deletes the directory then
     * writes the five data files from the in-memory template. Reset always goes through here
     * so it restores the factory state; the first activation also uses it.
     */
    public void rebuild(String personaId) throws IOException {
        LedgerState template = template(personaId);
        File dir = directoryFor(personaId);
        deleteRecursively(dir);
        if (!dir.mkdirs() && !dir.isDirectory()) throw new IOException("Cannot create persona directory: " + dir);
        String[][] files = {
            accountsLines(template), transactionsLines(template), budgetsLines(template),
            loansLines(template), payeesLines(template)
        };
        String[] names = {"accounts.txt", "transactions.txt", "budgets.txt", "loans.txt", "payees.txt"};
        for (int i = 0; i < names.length; i++) {
            File tmp = new File(dir, names[i] + ".tmp");
            try (java.io.FileOutputStream stream = new java.io.FileOutputStream(tmp);
                 java.io.BufferedWriter out = new java.io.BufferedWriter(
                     new java.io.OutputStreamWriter(stream, StandardCharsets.UTF_8))) {
                for (int j = 0; j < files[i].length; j++) {
                    out.write(files[i][j]);
                    out.newLine();
                }
                out.flush();
                stream.getFD().sync();
            }
            File target = new File(dir, names[i]);
            if (!tmp.renameTo(target)) {
                // Stream-copy fallback when rename fails across filesystems or on locked files.
                try (java.io.FileInputStream in = new java.io.FileInputStream(tmp);
                     java.io.FileOutputStream out = new java.io.FileOutputStream(target)) {
                    byte[] buffer = new byte[8192];
                    int read = in.read(buffer);
                    while (read > 0) { out.write(buffer, 0, read); read = in.read(buffer); }
                }
                tmp.delete();
            }
        }
        // Anchor month: ensureMaterialised re-shifts the fixtures when the clock moves on.
        File anchor = new File(dir, ".anchor");
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(anchor);
             java.io.OutputStreamWriter out = new java.io.OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
            out.write(YearMonth.now().toString());
            out.flush();
            stream.getFD().sync();
        }
        // Template version: an older materialised folder rebuilds on the next activation.
        File templateVersion = new File(dir, ".template");
        try (java.io.FileOutputStream stream = new java.io.FileOutputStream(templateVersion);
             java.io.OutputStreamWriter out = new java.io.OutputStreamWriter(stream, StandardCharsets.UTF_8)) {
            out.write(TEMPLATE_VERSION);
            out.flush();
            stream.getFD().sync();
        }
    }

    private static String[] accountsLines(LedgerState template) {
        String[] lines = new String[template.accounts.size()];
        for (int i = 0; i < lines.length; i++) lines[i] = template.accounts.at(i).toFileRecord();
        return lines;
    }

    private static String[] transactionsLines(LedgerState template) {
        String[] lines = new String[template.transactions.size()];
        for (int i = 0; i < lines.length; i++) lines[i] = template.transactions.at(i).toFileRecord();
        return lines;
    }

    private static String[] budgetsLines(LedgerState template) {
        String[] lines = new String[template.budgets.size()];
        for (int i = 0; i < lines.length; i++) lines[i] = template.budgets.at(i).toFileRecord();
        return lines;
    }

    private static String[] loansLines(LedgerState template) {
        String[] lines = new String[template.loans.size()];
        for (int i = 0; i < lines.length; i++) lines[i] = template.loans.at(i).toFileRecord();
        return lines;
    }

    private static String[] payeesLines(LedgerState template) {
        String[] lines = new String[template.payees.size()];
        for (int i = 0; i < lines.length; i++) lines[i] = template.payees.at(i).toFileRecord();
        return lines;
    }

    private int countLines(String personaId, int table) {
        File dir = directoryFor(personaId);
        String[] names = {"accounts.txt", "transactions.txt", "budgets.txt", "loans.txt", "payees.txt"};
        File file = new File(dir, names[table]);
        if (!file.isFile()) return 0;
        int total = 0;
        try (java.io.BufferedReader in = new java.io.BufferedReader(
                 new java.io.InputStreamReader(new java.io.FileInputStream(file), StandardCharsets.UTF_8))) {
            while (in.readLine() != null) total++;
        } catch (IOException ex) {
            return 0;
        }
        return total;
    }

    private static void deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (int i = 0; i < children.length; i++) deleteRecursively(children[i]);
            }
        }
        file.delete();
    }

    /** True when the id matches a known persona. */
    public static boolean isKnown(String personaId) {
        for (int i = 0; i < PERSONAS.length; i++) {
            if (PERSONAS[i][0].equals(personaId)) return true;
        }
        return false;
    }

    /**
     * Builds the template ledger for one persona. Accounts use Account.restore (bypassing the
     * creation cap so fixtures can hold realistic balances) and transactions use the file-parse
     * path (Transaction.create) so every fixture row passes exactly the validation a real row does.
     */
    private static LedgerState template(String personaId) {
        switch (personaId) {
            case "student" -> { return studentTemplate(); }
            case "shopee-seller" -> { return sellerTemplate(); }
            case "freelancer" -> { return freelancerTemplate(); }
            case "investor" -> { return investorTemplate(); }
            default -> throw new IllegalArgumentException("Unknown persona: " + personaId);
        }
    }

    private static void addAccount(LedgerState state, String type, String id, String name, String balance, String extra) {
        state.addAccount(Account.restore(type, id, name, balance, extra));
    }

    private static void addTx(LedgerState state, String type, String id, String accountId, String category,
                              String amount, String date, String description, String extra) {
        state.addTransaction(Transaction.create(type, id, state.accounts.require(accountId), category,
            amount, shiftDate(date), description, false, extra));
    }

    private static void addBudget(LedgerState state, String id, String category, String limit, int threshold, String month) {
        state.putBudget(new Budget(id, category, limit, Integer.toString(threshold), shiftMonth(month)), false);
    }

    /**
     * Shifts a fixture date so the demo always runs against the current calendar: the offset is
     * the month distance between the fixture month and the anchor 2026-12, applied forwards
     * from now. The day is kept but clamped to the target month length (and to today when the
     * target month is the current one) so no fixture date lands in the future.
     */
    public static String shiftDate(String iso, LocalDate today) {
        LocalDate date = LocalDate.parse(iso);
        long offset = YearMonth.of(2026, 12).until(YearMonth.from(date), java.time.temporal.ChronoUnit.MONTHS);
        YearMonth target = YearMonth.from(today).plusMonths(offset);
        int day = Math.min(date.getDayOfMonth(), target.lengthOfMonth());
        if (target.equals(YearMonth.from(today))) day = Math.min(day, today.getDayOfMonth());
        return target.atDay(day).toString();
    }

    /** Public path: shift against the real system clock. */
    private static String shiftDate(String iso) {
        return shiftDate(iso, LocalDate.now());
    }

    /** Same clock-following shift for a YYYY-MM budget month. */
    public static String shiftMonth(String yyyyMm, LocalDate today) {
        YearMonth month = YearMonth.parse(yyyyMm);
        long offset = YearMonth.of(2026, 12).until(month, java.time.temporal.ChronoUnit.MONTHS);
        return YearMonth.from(today).plusMonths(offset).toString();
    }

    /** Public path: shift against the real system clock. */
    private static String shiftMonth(String yyyyMm) {
        return shiftMonth(yyyyMm, LocalDate.now());
    }

    // ---------- student ----------

    private static LedgerState studentTemplate() {
        LedgerState state = new LedgerState();
        addAccount(state, "SAVINGS", "S001", "Maybank Student Savings", "620.00", "50.00");
        addAccount(state, "STUDENT_EWALLET", "S002", "Touch n Go eWallet", "180.00", "");
        addAccount(state, "STABLECOIN", "S003", "USDT Wallet", "150.00", "");
        addTx(state, "INCOME", "ST01", "S001", "Allowance", "800.00", "2026-10-01", "PTPTN living allowance", "");
        addTx(state, "INCOME", "ST02", "S001", "Part-time", "450.00", "2026-11-01", "Cafe weekend shifts", "");
        addTx(state, "INCOME", "ST03", "S001", "Allowance", "800.00", "2026-12-01", "PTPTN living allowance", "");
        addTx(state, "EXPENSE", "ST04", "S002", "Food", "12.50", "2026-10-05", "Nasi kandar lunch", "");
        addTx(state, "EXPENSE", "ST05", "S002", "Transport", "25.00", "2026-10-12", "Grab to KL Sentral", "");
        addTx(state, "EXPENSE", "ST06", "S002", "Food", "14.00", "2026-10-18", "Mamak dinner", "");
        addTx(state, "EXPENSE", "ST07", "S002", "Entertainment", "35.00", "2026-10-24", "Cinema with friends", "");
        addTx(state, "TRANSFER", "ST08", "S001", "Transfer", "200.00", "2026-11-15", "Top up TNG", "S002");
        addTx(state, "EXPENSE", "ST09", "S002", "Food", "18.00", "2026-11-08", "Chicken rice", "");
        addTx(state, "EXPENSE", "ST10", "S002", "Bills", "60.00", "2026-11-20", "Phone prepaid", "");
        // Birthday splurge: category average around RM15, this is 8x the average -> anomaly badge.
        addTx(state, "EXPENSE", "ST11", "S002", "Food", "120.00", "2026-11-22", "Birthday dinner", "");
        addTx(state, "EXPENSE", "ST12", "S002", "Food", "11.00", "2026-12-02", "Economy rice", "");
        addTx(state, "EXPENSE", "ST13", "S002", "Transport", "18.00", "2026-12-04", "LRT monthly pass top-up", "");
        addTx(state, "EXPENSE", "ST14", "S002", "Food", "15.50", "2026-12-05", "Mixed rice lunch", "");
        addBudget(state, "SB01", "Food", "300.00", 80, "2026-11");
        addBudget(state, "SB02", "Transport", "120.00", 80, "2026-11");
        addBudget(state, "SB03", "Food", "450.00", 80, "2026-12");
        addBudget(state, "SB04", "Transport", "120.00", 80, "2026-12");
        addBudget(state, "SB05", "Entertainment", "100.00", 75, "2026-12");
        addBudget(state, "SB06", "Bills", "80.00", 90, "2026-12");
        state.loans.add(new Loan("SL01", "S001", "STUDY", "3000.00", "36", "3060.00", shiftDate("2026-10-01"), "ACTIVE"));
        state.addPayee(new Payee("SP01", "Makan Partner", "MOBILE", "0123456789", ""));
        state.addPayee(new Payee("SP02", "Hafiz Housemate", "MOBILE", "0172345678", "Maybank"));
        return state;
    }

    // ---------- shopee-seller ----------

    private static LedgerState sellerTemplate() {
        LedgerState state = new LedgerState();
        addAccount(state, "SAVINGS", "B001", "Business Operating Account", "4800.00", "100.00");
        addAccount(state, "STUDENT_EWALLET", "B002", "TNG Business Wallet", "900.00", "");
        addTx(state, "INCOME", "BT01", "B001", "Sales", "1250.00", "2026-11-05", "Shopee payout week 1", "");
        addTx(state, "INCOME", "BT02", "B001", "Sales", "1580.00", "2026-11-12", "Shopee payout week 2", "");
        addTx(state, "INCOME", "BT03", "B001", "Sales", "1390.00", "2026-11-19", "Shopee payout week 3", "");
        addTx(state, "INCOME", "BT04", "B001", "Sales", "1720.00", "2026-11-26", "Shopee payout week 4", "");
        addTx(state, "EXPENSE", "BT05", "B001", "Stock", "620.00", "2026-11-04", "Supplier restock phone cases", "");
        addTx(state, "EXPENSE", "BT06", "B001", "Shipping", "180.00", "2026-11-06", "J&T bulk shipping", "");
        addTx(state, "EXPENSE", "BT07", "B001", "Stock", "740.00", "2026-11-15", "Supplier restock cables", "");
        addTx(state, "EXPENSE", "BT08", "B001", "Shipping", "210.00", "2026-11-20", "Ninja Van shipping", "");
        // Ads overspend: RM400 against a RM300 budget -> red over-budget gauge.
        addTx(state, "EXPENSE", "BT09", "B001", "Ads", "400.00", "2026-11-18", "Shopee ads boost 11.11", "");
        addTx(state, "INCOME", "BT10", "B001", "Sales", "640.00", "2026-12-03", "Shopee payout 12.12 warm-up", "");
        addTx(state, "EXPENSE", "BT11", "B001", "Stock", "510.00", "2026-12-02", "Supplier restock chargers", "");
        addTx(state, "EXPENSE", "BT12", "B001", "Shipping", "160.00", "2026-12-04", "J&T bulk shipping", "");
        addTx(state, "TRANSFER", "BT13", "B001", "Transfer", "600.00", "2026-12-05", "Move float to business wallet", "B002");
        addTx(state, "EXPENSE", "BT14", "B002", "Packaging", "85.00", "2026-12-05", "Bubble mailers and boxes", "");
        addBudget(state, "BB01", "Stock", "2500.00", 85, "2026-12");
        addBudget(state, "BB02", "Shipping", "600.00", 80, "2026-12");
        addBudget(state, "BB03", "Ads", "300.00", 75, "2026-12");
        addBudget(state, "BB04", "Packaging", "250.00", 85, "2026-12");
        addBudget(state, "BB05", "Stock", "2200.00", 85, "2026-11");
        addTx(state, "INCOME", "BT15", "B001", "Sales", "1100.00", "2026-10-08", "Shopee payout week 1", "");
        addTx(state, "INCOME", "BT16", "B001", "Sales", "1300.00", "2026-10-22", "Shopee payout week 3", "");
        addTx(state, "EXPENSE", "BT17", "B001", "Stock", "560.00", "2026-10-06", "Supplier restock phone cases", "");
        addTx(state, "EXPENSE", "BT18", "B001", "Shipping", "170.00", "2026-10-09", "J&T bulk shipping", "");
        addTx(state, "EXPENSE", "BT19", "B001", "Ads", "240.00", "2026-10-15", "Shopee ads boost 10.10", "");
        addBudget(state, "BB07", "Stock", "2200.00", 85, "2026-10");
        addBudget(state, "BB08", "Ads", "300.00", 75, "2026-10");
        addBudget(state, "BB06", "Ads", "300.00", 75, "2026-11");
        state.addPayee(new Payee("BP01", "Shopee Payout", "ACCOUNT", "123456789012", "ShopeePay"));
        state.addPayee(new Payee("BP02", "Packaging Supplier", "MOBILE", "0198765432", ""));
        return state;
    }

    // ---------- freelancer ----------

    private static LedgerState freelancerTemplate() {
        LedgerState state = new LedgerState();
        addAccount(state, "SAVINGS", "F001", "Freelance Float Account", "2100.00", "300.00");
        addAccount(state, "STABLECOIN", "F002", "USDT Income Wallet", "500.00", "");
        addTx(state, "INCOME", "FT01", "F001", "Freelance", "3800.00", "2026-09-30", "Upwork design contract", "");
        addTx(state, "INCOME", "FT02", "F001", "Freelance", "1200.00", "2026-10-18", "Logo design client", "");
        addTx(state, "INCOME", "FT03", "F001", "Freelance", "400.00", "2026-11-07", "Small gig editing", "");
        addTx(state, "INCOME", "FT04", "F001", "Freelance", "2600.00", "2026-12-01", "Web revamp milestone", "");
        addTx(state, "EXPENSE", "FT05", "F001", "Laptop Repair", "850.00", "2026-11-09", "MacBook screen replacement", "");
        addTx(state, "EXPENSE", "FT06", "F001", "Tax Saving", "450.00", "2026-11-25", "LHDN tax set-aside", "");
        addTx(state, "EXPENSE", "FT07", "F001", "Food", "520.00", "2026-11-20", "Mixed groceries and meals", "");
        addTx(state, "EXPENSE", "FT08", "F001", "Software", "160.00", "2026-11-12", "Adobe subscription", "");
        addTx(state, "EXPENSE", "FT09", "F001", "Rent", "900.00", "2026-11-28", "Flat rent with housemates", "");
        addTx(state, "EXPENSE", "FT10", "F001", "Tax Saving", "300.00", "2026-12-04", "LHDN tax set-aside December", "");
        addBudget(state, "FB01", "Tax Saving", "500.00", 90, "2026-12");
        addBudget(state, "FB02", "Food", "600.00", 80, "2026-12");
        addBudget(state, "FB03", "Rent", "900.00", 100, "2026-12");
        addBudget(state, "FB04", "Software", "180.00", 80, "2026-12");
        addBudget(state, "FB05", "Emergency Fund", "800.00", 70, "2026-12");
        addBudget(state, "FB06", "Equipment", "500.00", 80, "2026-12");
        state.addPayee(new Payee("FP01", "LHDN Tax Payment", "ACCOUNT", "888812345678", ""));
        state.addPayee(new Payee("FP02", "Studio Assistant", "MOBILE", "0167788990", "CIMB Bank"));
        return state;
    }

    // ---------- investor ----------

    private static LedgerState investorTemplate() {
        LedgerState state = new LedgerState();
        addAccount(state, "SAVINGS", "V001", "Funding Savings Account", "2800.00", "200.00");
        addAccount(state, "STABLECOIN", "V002", "USDT Brokerage Wallet", "1150.00", "");
        addTx(state, "INCOME", "VT01", "V001", "Salary", "3800.00", "2026-10-25", "Net salary", "");
        addTx(state, "INCOME", "VT02", "V001", "Salary", "3800.00", "2026-11-25", "Net salary", "");
        addTx(state, "INCOME", "VT03", "V001", "Trading Profit", "340.00", "2026-11-18", "Realized gain on partial position", "");
        addTx(state, "TRANSFER", "VT04", "V001", "Transfer", "400.00", "2026-11-05", "Fund brokerage for DCA", "V002");
        addTx(state, "EXPENSE", "VT06", "V002", "DCA Investing", "350.00", "2026-11-06", "Monthly DCA buy", "");
        addTx(state, "EXPENSE", "VT07", "V002", "Trading Fees", "12.00", "2026-11-06", "Brokerage commission", "");
        addTx(state, "TRANSFER", "VT05", "V001", "Transfer", "400.00", "2026-12-05", "Fund brokerage for DCA", "V002");
        addTx(state, "EXPENSE", "VT08", "V002", "DCA Investing", "350.00", "2026-12-05", "Monthly DCA buy", "");
        // Dip-buy splurge: more than double the usual RM350 DCA -> anomaly badge.
        addTx(state, "EXPENSE", "VT09", "V002", "DCA Investing", "780.00", "2026-12-06", "Bought the dip", "");
        addTx(state, "EXPENSE", "VT10", "V002", "Trading Fees", "18.00", "2026-12-06", "Brokerage commission on dip buy", "");
        addTx(state, "EXPENSE", "VT11", "V001", "Living Expenses", "1400.00", "2026-11-20", "Rent food and transport", "");
        addBudget(state, "VB01", "DCA Investing", "800.00", 85, "2026-12");
        addBudget(state, "VB02", "Trading Fees", "60.00", 80, "2026-12");
        addBudget(state, "VB03", "Living Expenses", "1500.00", 85, "2026-12");
        state.addPayee(new Payee("VP01", "Brokerage Funding", "ACCOUNT", "777788889999", ""));
        state.addPayee(new Payee("VP02", "Aina Rahman", "MOBILE", "0193344556", "RHB Bank"));
        return state;
    }
}
