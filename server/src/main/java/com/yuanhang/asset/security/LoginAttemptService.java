package com.yuanhang.asset.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * E5 登录防爆破：内存滑动失败计数（维度 = IP + 用户名）。
 *
 * <p>连续失败达阈值即锁定一段时间，锁定期间即使口令正确也拒绝并返回剩余时间；
 * 登录成功即清零。计数只存于进程内存，重启即失效——对单实例部署足够，
 * 集群部署时应替换为 Redis 等共享存储（见 README「已知边界」）。
 */
@Component
public class LoginAttemptService {

    /** 失败阈值：达到即锁定。 */
    @Value("${app.security.login-max-fail:5}")
    private int maxFail;

    /** 锁定时长（分钟）。 */
    @Value("${app.security.login-lock-minutes:10}")
    private int lockMinutes;

    private static final class Attempt {
        int failures;
        Instant lockedUntil;
    }

    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();

    private String key(String ip, String username) {
        return (ip == null ? "unknown" : ip) + "|" + (username == null ? "" : username.toLowerCase());
    }

    /** 锁定剩余秒数；0 表示未锁定。 */
    public long lockedSeconds(String ip, String username) {
        Attempt a = attempts.get(key(ip, username));
        if (a == null || a.lockedUntil == null) {
            return 0;
        }
        long remain = Duration.between(Instant.now(), a.lockedUntil).getSeconds();
        if (remain <= 0) {
            attempts.remove(key(ip, username));
            return 0;
        }
        return remain;
    }

    /** 记录一次失败；返回是否已达锁定。 */
    public boolean recordFailure(String ip, String username) {
        Attempt a = attempts.computeIfAbsent(key(ip, username), k -> new Attempt());
        synchronized (a) {
            if (a.lockedUntil != null && Instant.now().isAfter(a.lockedUntil)) {
                a.lockedUntil = null;
                a.failures = 0;
            }
            a.failures++;
            if (a.failures >= maxFail) {
                a.lockedUntil = Instant.now().plus(Duration.ofMinutes(lockMinutes));
                return true;
            }
            return false;
        }
    }

    /** 登录成功：清零该维度的失败计数与锁定。 */
    public void reset(String ip, String username) {
        attempts.remove(key(ip, username));
    }

    public int maxFail() {
        return maxFail;
    }

    public int lockMinutes() {
        return lockMinutes;
    }
}
