package my.um.fop.model;

public interface FinanceRecord {
    String id();
    String toFileRecord();
    String toJson();
}
