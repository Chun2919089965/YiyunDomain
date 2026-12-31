package cn.chlchun.yiyundomain.paper.config;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;

public record BackupPolicy(boolean enabled, String daily, int keepDaily, int keepWeekly, int keepMonthly, boolean includeSettings,
                           boolean languages, boolean interfaces, java.time.ZoneId zone, boolean notifySuccess) {
    public BackupPolicy(boolean enabled, String daily, int days, int weeks, int months, boolean include) {
        this(enabled, daily, days, weeks, months, include, include, include, java.time.ZoneId.systemDefault(), false);
    }

    static BackupPolicy load(ConfigFiles files) throws ConfigException {
        String file = ConfigFiles.MAIN;
        var root = files.mainSection("backup");
        String time = root.node("schedule", "time").getString("");
        String zone = root.node("schedule", "time-zone").getString("");
        try { LocalTime.parse(time); }
        catch (DateTimeParseException invalid) { throw new ConfigException(file, "backup.schedule.time", "需要 24 小时时间，如 04:00"); }
        java.time.ZoneId selected;
        try { selected = zone.isBlank() ? java.time.ZoneId.systemDefault() : java.time.ZoneId.of(zone); }
        catch (java.time.DateTimeException invalid) { throw new ConfigException(file, "backup.schedule.time-zone", "请填写有效时区或留空"); }
        var keep = root.node("retention");
        int daily = ConfigFiles.map(file, keep.node("daily"), Integer.class);
        int weekly = ConfigFiles.map(file, keep.node("weekly"), Integer.class);
        int monthly = ConfigFiles.map(file, keep.node("monthly"), Integer.class);
        Settings.between(file, "backup.retention.daily", daily, 1, 365);
        Settings.between(file, "backup.retention.weekly", weekly, 0, 104);
        Settings.between(file, "backup.retention.monthly", monthly, 0, 120);
        return new BackupPolicy(ConfigFiles.map(file, root.node("enabled"), Boolean.class), time, daily, weekly, monthly,
                ConfigFiles.map(file, root.node("contents", "settings"), Boolean.class),
                ConfigFiles.map(file, root.node("contents", "languages"), Boolean.class),
                ConfigFiles.map(file, root.node("contents", "interfaces"), Boolean.class), selected,
                ConfigFiles.map(file, root.node("notifications", "on-success"), Boolean.class));
    }
}
