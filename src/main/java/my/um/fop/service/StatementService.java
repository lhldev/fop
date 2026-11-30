package my.um.fop.service;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import my.um.fop.exception.EntityNotFoundException;
import my.um.fop.exception.InvalidRequestException;
import my.um.fop.model.Account;
import my.um.fop.model.Transaction;
import my.um.fop.util.Json;

/**
 * Monthly statement queries and the human-readable statement report files.
 */
public class StatementService {

    /** Shared core service. */
    private final BankService core;

    /** Transaction lookup service. */
    private final TransactionService transactions;

    /** Month format pattern. */
    private static final String MONTH_PATTERN = "^[0-9]{4}-(0[1-9]|1[0-2])$";

    /**
     * Creates the statement service.
     *
     * @param core the shared core service
     * @param transactions the transaction lookup service
     */
    public StatementService(BankService core, TransactionService transactions) {
        this.core = core;
        this.transactions = transactions;
    }

    /**
     * Returns the transactions of an account for a month, date ascending.
     *
     * @param accountId the account id
     * @param month the month as YYYY-MM
     * @return exact-size array of matching transactions
     * @throws EntityNotFoundException if the account does not exist
     * @throws InvalidRequestException if the month format is invalid
     */
    public Transaction[] statementLines(String accountId, String month)
            throws EntityNotFoundException, InvalidRequestException {
        core.requireAccount(accountId);
        validateMonth(month);
        Transaction[] all = transactions.findTransactions(accountId, null, null, null, "date", "asc");
        Transaction[] temp = new Transaction[all.length];
        int matched = 0;
        for (int i = 0; i < all.length; i++) {
            if (month.equals(all[i].getDate().toString().substring(0, 7))) {
                temp[matched] = all[i];
                matched++;
            }
        }
        Transaction[] result = new Transaction[matched];
        for (int i = 0; i < matched; i++) {
            result[i] = temp[i];
        }
        return result;
    }

    /**
     * Builds the monthly statement JSON and saves the report file.
     *
     * @param accountId the account id
     * @param month the month as YYYY-MM
     * @return the statement JSON string
     * @throws EntityNotFoundException if the account does not exist
     * @throws InvalidRequestException if the month format is invalid
     * @throws IOException if the report file cannot be written
     */
    public synchronized String getStatement(String accountId, String month)
            throws EntityNotFoundException, InvalidRequestException, IOException {
        Account account = core.requireAccount(accountId);
        validateMonth(month);
        Transaction[] lines = statementLines(accountId, month);

        BigDecimal totalIn = new BigDecimal("0.00");
        BigDecimal totalOut = new BigDecimal("0.00");
        for (int i = 0; i < lines.length; i++) {
            Transaction tx = lines[i];
            String recordType = tx.getRecordType();
            boolean transferTarget = "TRANSFER".equals(recordType)
                    && account.getId().equals(tx.getExtraField());
            if ("INCOME".equals(recordType) || transferTarget) {
                totalIn = totalIn.add(tx.getAmount());
            } else {
                totalOut = totalOut.add(tx.getAmount()).add(account.calculateFee(tx.getAmount()));
            }
        }

        String reportFile = saveStatementReport(accountId, month);

        StringBuilder sb = new StringBuilder();
        sb.append("{\"accountId\":").append(Json.quote(account.getId()));
        sb.append(",\"month\":").append(Json.quote(month));
        sb.append(",\"count\":").append(lines.length);
        sb.append(",\"totalIn\":\"").append(moneyString(totalIn)).append("\"");
        sb.append(",\"totalOut\":\"").append(moneyString(totalOut)).append("\"");
        sb.append(",\"currentBalance\":\"").append(moneyString(account.getBalance())).append("\"");
        sb.append(",\"reportFile\":").append(Json.quote(reportFile));
        sb.append(",\"transactions\":[");
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append(lines[i].toJson());
        }
        sb.append("]}");
        return sb.toString();
    }

    /**
     * Writes the human-readable statement report file.
     *
     * @param accountId the account id
     * @param month the month as YYYY-MM
     * @return the path of the written file
     * @throws EntityNotFoundException if the account does not exist
     * @throws InvalidRequestException if the month format is invalid
     * @throws IOException if the file cannot be written
     */
    public synchronized String saveStatementReport(String accountId, String month)
            throws EntityNotFoundException, InvalidRequestException, IOException {
        Account account = core.requireAccount(accountId);
        validateMonth(month);
        Transaction[] lines = statementLines(accountId, month);

        BigDecimal totalIn = new BigDecimal("0.00");
        BigDecimal totalOut = new BigDecimal("0.00");
        for (int i = 0; i < lines.length; i++) {
            Transaction tx = lines[i];
            String recordType = tx.getRecordType();
            boolean transferTarget = "TRANSFER".equals(recordType)
                    && account.getId().equals(tx.getExtraField());
            if ("INCOME".equals(recordType) || transferTarget) {
                totalIn = totalIn.add(tx.getAmount());
            } else {
                totalOut = totalOut.add(tx.getAmount()).add(account.calculateFee(tx.getAmount()));
            }
        }

        File reportsDir = new File(core.getDataDir(), "reports");
        if (!reportsDir.exists()) {
            reportsDir.mkdirs();
        }
        String safeId = sanitizeFileName(account.getId());
        File report = new File(reportsDir, "statement_" + safeId + "_" + month + ".txt");

        OutputStreamWriter writer = null;
        try {
            writer = new OutputStreamWriter(new FileOutputStream(report), StandardCharsets.UTF_8);
            writer.write(buildReportText(account, month, lines, totalIn, totalOut));
        } finally {
            if (writer != null) {
                writer.close();
            }
        }
        return report.getPath();
    }

    /**
     * Builds the plain-text report content.
     *
     * @param account the account
     * @param month the month as YYYY-MM
     * @param lines the statement transactions, date ascending
     * @param totalIn the computed total inflow
     * @param totalOut the computed total outflow
     * @return the report text
     */
    private String buildReportText(Account account, String month, Transaction[] lines,
            BigDecimal totalIn, BigDecimal totalOut) {
        DateTimeFormatter stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        sb.append("FOP Mock Bank - Monthly Statement\n");
        sb.append("=================================\n");
        sb.append(String.format(Locale.ROOT, "Account : %s (%s)%n",
                account.getId(), account.getName()));
        sb.append(String.format(Locale.ROOT, "Type    : %s%n", account.getRecordType()));
        sb.append(String.format(Locale.ROOT, "Month   : %s%n", month));
        sb.append(String.format(Locale.ROOT, "Generated: %s%n",
                LocalDateTime.now().format(stamp)));
        sb.append("---------------------------------\n");
        sb.append(String.format(Locale.ROOT, "%-10s %-14s %-8s %-12s %9s  %-30s%n",
                "Date", "Id", "Type", "Category", "Amount", "Description"));
        for (int i = 0; i < lines.length; i++) {
            Transaction tx = lines[i];
            String recordType = tx.getRecordType();
            boolean transferTarget = "TRANSFER".equals(recordType)
                    && account.getId().equals(tx.getExtraField());
            boolean moneyIn = "INCOME".equals(recordType) || transferTarget;
            BigDecimal lineAmount = tx.getAmount();
            if (!moneyIn) {
                lineAmount = lineAmount.add(account.calculateFee(tx.getAmount()));
            }
            sb.append(String.format(Locale.ROOT, "%-10s %-14s %-8s %-12s %s%9s  %-30s%n",
                    tx.getDate().toString(),
                    truncate(tx.getId(), 14),
                    recordType,
                    truncate(tx.getCategory(), 12),
                    moneyIn ? "IN  " : "OUT ",
                    moneyString(lineAmount),
                    tx.getDescription() == null ? "" : tx.getDescription()));
        }
        sb.append("---------------------------------\n");
        sb.append(String.format(Locale.ROOT, "Transactions: %d%n", lines.length));
        sb.append(String.format(Locale.ROOT, "Total IN : %s%n", moneyString(totalIn)));
        sb.append(String.format(Locale.ROOT, "Total OUT: %s%n", moneyString(totalOut)));
        sb.append(String.format(Locale.ROOT, "Current balance: %s%n", moneyString(account.getBalance())));
        return sb.toString();
    }

    /**
     * Validates the YYYY-MM month format.
     *
     * @param month the raw month string
     * @throws InvalidRequestException if the format is invalid
     */
    private void validateMonth(String month) throws InvalidRequestException {
        if (month == null || !month.matches(MONTH_PATTERN)) {
            throw new InvalidRequestException("Month must be in YYYY-MM format");
        }
    }

    /**
     * Formats a monetary value as a 2-decimal string.
     *
     * @param value the value
     * @return the formatted string
     */
    private static String moneyString(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * Removes file-name-unsafe characters from an account id.
     *
     * @param id the raw account id
     * @return the id restricted to letters, digits, underscore and hyphen
     */
    private static String sanitizeFileName(String id) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Truncates a string to a maximum length.
     *
     * @param value the value
     * @param max the maximum length
     * @return the truncated value
     */
    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}
