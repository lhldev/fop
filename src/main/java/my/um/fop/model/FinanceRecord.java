package my.um.fop.model;

/**
 * Contract shared by every persisted record: exposes its id, pipe-delimited file record and JSON form.
 */
public interface FinanceRecord {
    String id();
    String toFileRecord();
    String toJson();
}
