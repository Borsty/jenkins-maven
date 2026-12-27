package shop;

import org.junit.Assert;
import org.junit.Test;

public class VoucherTest {
    @Test
    public void appliesVoucher() throws Exception {
        Thread.sleep(Long.getLong("sleep", 0));
        Assert.assertEquals("ok", System.getProperty("voucher"));
    }
}
