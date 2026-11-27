package com.yuanhang.asset;

import com.yuanhang.asset.asset.service.DepreService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DepreServiceTest {

    private final DepreService service = new DepreService();

    @Test
    void 直线法零期净值为原值() {
        Map<String, Object> r = service.compute(new BigDecimal("10000"), 60,
                DepreService.METHOD_STRAIGHT, LocalDate.now());
        assertEquals(new BigDecimal("166.67"), r.get("monthlyDepre"));
        assertEquals(new BigDecimal("10000.00"), r.get("netValue"));
        assertEquals(0L, r.get("elapsedMonths"));
    }

    @Test
    void 直线法24期后净值为5999余92() {
        Map<String, Object> r = service.compute(new BigDecimal("10000"), 60,
                DepreService.METHOD_STRAIGHT, LocalDate.now().minusMonths(24));
        assertEquals(24L, r.get("elapsedMonths"));
        assertEquals(new BigDecimal("5999.92"), r.get("netValue"));
    }

    @Test
    void 直线法到期净值归零() {
        Map<String, Object> r = service.compute(new BigDecimal("10000"), 60,
                DepreService.METHOD_STRAIGHT, LocalDate.now().minusMonths(120));
        assertEquals(60L, r.get("elapsedMonths"));
        assertEquals(new BigDecimal("0.00"), r.get("netValue"));
    }

    @Test
    void 双倍余额递减首期折旧为原值除以年限一半的月摊() {
        BigDecimal price = new BigDecimal("12999");
        int life = 60;
        Map<String, Object> r = service.compute(price, life,
                DepreService.METHOD_DOUBLE_DECLINING, LocalDate.now());
        BigDecimal expected = price.multiply(BigDecimal.valueOf(2))
                .divide(BigDecimal.valueOf(life), 10, java.math.RoundingMode.HALF_UP)
                .setScale(2, java.math.RoundingMode.HALF_UP);
        assertEquals(expected, r.get("monthlyDepre"));
        assertEquals(price, r.get("netValue"));
    }

    @Test
    void 非法入参被拒绝() {
        assertThrows(IllegalArgumentException.class,
                () -> service.compute(BigDecimal.ZERO, 60, "1", LocalDate.now()));
        assertThrows(IllegalArgumentException.class,
                () -> service.compute(new BigDecimal("100"), 0, "1", LocalDate.now()));
    }
}
