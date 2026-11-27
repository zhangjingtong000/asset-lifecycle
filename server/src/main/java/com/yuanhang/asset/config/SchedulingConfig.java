package com.yuanhang.asset.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 启用定时任务（G5 到期提醒 / 超期扫描）。 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}
