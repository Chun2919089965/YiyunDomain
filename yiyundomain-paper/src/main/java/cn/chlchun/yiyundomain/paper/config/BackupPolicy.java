package cn.chlchun.yiyundomain.paper.config;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import org.spongepowered.configurate.objectmapping.ConfigSerializable;

@ConfigSerializable
public record BackupPolicy(boolean enabled, String daily, int keepDaily, int keepWeekly, int keepMonthly, boolean includeSettings) {
    static BackupPolicy load(ConfigFiles files) throws ConfigException {
        String name = "backup.yml";
        BackupPolicy policy = ConfigFiles.map(name, files.load(name), BackupPolicy.class);
        try { LocalTime.parse(policy.daily()); }
        catch (DateTimeParseException invalid) { throw new ConfigException(name, "daily", "需要 24 小时时间，如 04:00"); }
        Settings.between(name, "keep-daily", policy.keepDaily(), 1, 365);
        Settings.between(name, "keep-weekly", policy.keepWeekly(), 0, 104);
        Settings.between(name, "keep-monthly", policy.keepMonthly(), 0, 120);
        return policy;
    }
}
