package my.um.fop.model;

import my.um.fop.service.BillerDirectory;
import static my.um.fop.util.Json.quote;

/** A user-saved utility bill: biller, biller account number and optional nickname. */
public final class SavedBill implements FinanceRecord {
    public final String id, biller, accountNo, nickname;

    public SavedBill(String id, String biller, String accountNo, String nickname) {
        this.id = FinanceFields.id(id);
        this.biller = BillerDirectory.code(biller);
        this.accountNo = BillerDirectory.validateAccount(this.biller, accountNo);
        String nick = FinanceFields.text(nickname);
        if (nick.length() > 40) throw new IllegalArgumentException("Nickname must be 40 characters or fewer.");
        this.nickname = nick;
    }

    public String id() { return id; }

    public String toFileRecord() {
        return String.join("|", "SAVEDBILL", id, biller, accountNo, nickname);
    }

    public String toJson() {
        return "{\"id\":" + quote(id) + ",\"biller\":" + quote(biller)
            + ",\"billerLabel\":" + quote(BillerDirectory.label(biller))
            + ",\"accountNo\":" + quote(accountNo)
            + ",\"nickname\":" + quote(nickname)
            + ",\"logo\":" + quote(BillerDirectory.logo(biller)) + "}";
    }
}
