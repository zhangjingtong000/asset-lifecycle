package com.yuanhang.asset.asset.service;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 折旧计算。
 * 直线法（'1'）：月折旧 = 原值 / 使用月数，净值 = 原值 - 月折旧 × 已使用月数，下限 0。
 * 双倍余额递减（'2'）：按月折算，月折旧 = 剩余净值 × 2 / 使用月数。
 * 简化说明：未做"最后两年改直线"的会计惯例处理，适合教学演示场景。
 */
@Service
public class DepreService {

    public static final String METHOD_STRAIGHT = "1";
    public static final String METHOD_DOUBLE_DECLINING = "2";

    public Map<String, Object> compute(BigDecimal price, Integer usefulLife, String method, LocalDate purchaseDate) {
        if (price == null || price.signum() <= 0) {
            throw new IllegalArgumentException("购置价格必须大于 0");
        }
        if (usefulLife == null || usefulLife <= 0) {
            throw new IllegalArgumentException("使用年限（月）必须大于 0");
        }
        LocalDate start = purchaseDate == null ? LocalDate.now() : purchaseDate;
        long elapsed = Math.min(Math.max(ChronoUnit.MONTHS.between(start, LocalDate.now()), 0), usefulLife);

        BigDecimal monthly;
        BigDecimal netValue;

        if (METHOD_DOUBLE_DECLINING.equals(method)) {
            BigDecimal remaining = price;
            BigDecimal rate = BigDecimal.valueOf(2)
                    .divide(BigDecimal.valueOf(usefulLife), 10, RoundingMode.HALF_UP);
            for (int i = 0; i < elapsed; i++) {
                BigDecimal depre = remaining.multiply(rate).setScale(2, RoundingMode.HALF_UP);
                if (depre.compareTo(remaining) > 0) {
                    depre = remaining;
                }
                remaining = remaining.subtract(depre);
            }
            netValue = remaining;
            monthly = elapsed > 0
                    ? price.subtract(remaining).divide(BigDecimal.valueOf(elapsed), 2, RoundingMode.HALF_UP)
                    : remaining.multiply(rate).setScale(2, RoundingMode.HALF_UP);
        } else {
            monthly = price.divide(BigDecimal.valueOf(usefulLife), 2, RoundingMode.HALF_UP);
            BigDecimal net = price.subtract(monthly.multiply(BigDecimal.valueOf(elapsed)));
            netValue = net.signum() < 0 ? new BigDecimal("0.00") : net.setScale(2, RoundingMode.HALF_UP);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("method", method);
        result.put("methodName", METHOD_DOUBLE_DECLINING.equals(method) ? "双倍余额递减法" : "直线法");
        result.put("purchasePrice", price);
        result.put("usefulLife", usefulLife);
        result.put("elapsedMonths", elapsed);
        result.put("monthlyDepre", monthly);
        result.put("netValue", netValue);
        return result;
    }
    /**
     * 折旧曲线：从购置到寿命结束每个月的净值点（含已发生与未来预测）。
     * values[i] = 第 i 个月末净值；elapsedIndex = 当前月索引。
     */
    public Map<String, Object> curve(BigDecimal price, Integer usefulLife, String method, LocalDate purchaseDate) {
        if (price == null || price.signum() <= 0 || usefulLife == null || usefulLife <= 0) {
            throw new IllegalArgumentException("参数不合法");
        }
        LocalDate start = purchaseDate == null ? LocalDate.now() : purchaseDate;
        long elapsed = Math.min(Math.max(ChronoUnit.MONTHS.between(start, LocalDate.now()), 0), usefulLife);

        BigDecimal monthly;
        if (METHOD_DOUBLE_DECLINING.equals(method)) {
            monthly = price.multiply(BigDecimal.valueOf(2))
                    .divide(BigDecimal.valueOf(usefulLife), 10, RoundingMode.HALF_UP);
        } else {
            monthly = price.divide(BigDecimal.valueOf(usefulLife), 2, RoundingMode.HALF_UP);
        }

        List<Map<String, Object>> points = new ArrayList<>();
        BigDecimal remaining = price;
        int sample = Math.max(1, usefulLife / 24);
        for (int i = 0; i <= usefulLife; i++) {
            if (i % sample == 0 || i == usefulLife) {
                Map<String, Object> pt = new LinkedHashMap<>();
                pt.put("i", i);
                pt.put("v", remaining.setScale(2, RoundingMode.HALF_UP));
                points.add(pt);
            }
            BigDecimal depre;
            if (METHOD_DOUBLE_DECLINING.equals(method)) {
                depre = remaining.multiply(monthly).setScale(2, RoundingMode.HALF_UP);
                if (depre.compareTo(remaining) > 0) {
                    depre = remaining;
                }
            } else {
                depre = monthly;
            }
            remaining = remaining.subtract(depre);
            if (remaining.signum() < 0) {
                remaining = BigDecimal.ZERO;
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("points", points);
        out.put("elapsedIndex", elapsed);
        return out;
    }
}
