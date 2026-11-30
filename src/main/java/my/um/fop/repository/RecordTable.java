package my.um.fop.repository;

import my.um.fop.model.FinanceRecord;
import my.um.fop.exception.EntityNotFoundException;

/** A typed array with an explicit occupied prefix. */
public final class RecordTable<T extends FinanceRecord> {
    public interface Allocator<T> { T[] allocate(int length); }
    private final Allocator<T> allocator;
    private T[] rows;
    private int count;

    public RecordTable(Allocator<T> allocator) {
        this.allocator = allocator;
        this.rows = allocator.allocate(4);
    }

    public int size() { return count; }
    public T at(int index) { return rows[index]; }

    public int indexOf(String id) {
        for (int i = 0; i < count; i++) if (rows[i].id().equals(id)) return i;
        return -1;
    }

    public T require(String id) {
        int index = indexOf(id);
        if (index < 0) throw new EntityNotFoundException("Unknown record ID: " + id);
        return rows[index];
    }

    public void add(T record) {
        if (count == rows.length) {
            T[] larger = allocator.allocate(count == 0 ? 4 : count * 2);
            for (int i = 0; i < count; i++) larger[i] = rows[i];
            rows = larger;
        }
        rows[count++] = record;
    }

    public void replace(int index, T record) { rows[index] = record; }

    public void remove(String id) {
        int index = indexOf(id);
        if (index < 0) throw new EntityNotFoundException("Unknown record ID: " + id);
        for (int i = index; i < count - 1; i++) rows[i] = rows[i + 1];
        rows[--count] = null;
    }

    public String toJson() {
        StringBuilder result = new StringBuilder("[");
        for (int i = 0; i < count; i++) {
            if (i > 0) result.append(',');
            result.append(rows[i].toJson());
        }
        return result.append(']').toString();
    }
}
