import com.hms.model.*;
import com.hms.service.BillingRules;
import com.hms.exception.ValidationException;
import java.math.BigDecimal;
import java.util.List;

public class BillingRulesSmoke {
    static int passed;
    static BigDecimal n(String s) { return new BigDecimal(s); }
    static InvoiceItem item(String type, Integer med, int qty, String price) {
        InvoiceItem i = new InvoiceItem(); i.setItemType(type); i.setMedicineId(med); i.setDescription("Test item"); i.setQuantity(qty); i.setUnitPrice(n(price)); return i;
    }
    static void ok(String name, Runnable test) { test.run(); passed++; System.out.println("PASS " + name); }
    static void bad(String name, Runnable test) { try { test.run(); } catch (ValidationException e) { passed++; System.out.println("PASS " + name); return; } throw new AssertionError(name); }
    static BigDecimal bill(List<InvoiceItem> i, String d, String w, String p, PaymentMode m, String r) { return BillingRules.validate(i,n(d),n(w),n(p),m,r); }
    public static void main(String[] args) {
        var items = List.of(item("CONSULTATION",null,2,"500"));
        ok("valid subtotal", () -> { if (bill(items,"50","100","250",PaymentMode.CASH,null).compareTo(n("1000"))!=0) throw new AssertionError(); });
        ok("unpaid invoice", () -> bill(items,"0","0","0",null,null));
        ok("fully waived invoice", () -> bill(items,"0","1000","0",null,null));
        ok("UPI reference accepted for manual reconciliation", () -> bill(items,"0","0","100",PaymentMode.UPI,"TEST123"));
        ok("valid pharmacy item", () -> bill(List.of(item("PHARMACY",1,2,"32.50")),"0","0","0",null,null));
        bad("empty invoice", () -> bill(List.of(),"0","0","0",null,null));
        bad("negative quantity", () -> bill(List.of(item("LAB",null,-1,"50")),"0","0","0",null,null));
        bad("negative unit price", () -> bill(List.of(item("LAB",null,1,"-5")),"0","0","0",null,null));
        bad("discount exceeds subtotal", () -> bill(items,"1001","0","0",null,null));
        bad("combined waiver and discount exceed subtotal", () -> bill(items,"600","500","0",null,null));
        bad("overpayment", () -> bill(items,"50","100","851",PaymentMode.CASH,null));
        bad("negative payment", () -> bill(items,"0","0","-1",PaymentMode.CASH,null));
        bad("missing payment method", () -> bill(items,"0","0","1",null,null));
        bad("missing UPI reference", () -> bill(items,"0","0","1",PaymentMode.UPI,null));
        bad("placeholder UPI reference", () -> bill(items,"0","0","1",PaymentMode.UPI," pending "));
        bad("fractional paise", () -> bill(items,"0.001","0","0",null,null));
        bad("amount overflow", () -> bill(List.of(item("LAB",null,2,"99999999.99")),"0","0","0",null,null));
        bad("medicine ID missing", () -> bill(List.of(item("PHARMACY",null,1,"32")),"0","0","0",null,null));
        bad("medicine ID on non-pharmacy item", () -> bill(List.of(item("LAB",1,1,"32")),"0","0","0",null,null));
        bad("unknown item type", () -> bill(List.of(item("OTHER",null,1,"32")),"0","0","0",null,null));
        System.out.println("TOTAL: " + passed + " passed");
    }
}
