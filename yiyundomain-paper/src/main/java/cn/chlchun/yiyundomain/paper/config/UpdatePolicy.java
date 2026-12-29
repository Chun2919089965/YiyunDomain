package cn.chlchun.yiyundomain.paper.config;

import java.util.List;
import java.util.regex.Pattern;
import org.spongepowered.configurate.objectmapping.ConfigSerializable;

@ConfigSerializable
public record UpdatePolicy(boolean enabled, Channel channel, int startupDelaySeconds, int intervalHours, boolean notifyAdmins,
                           int joinRefreshMinutes, int remindHours, List<String> ignore) {
    public enum Channel { AUTO, DEV, ALPHA, BETA, RC, STABLE }

    public static final Pattern VERSION = Pattern.compile("v?([0-9]{1,8})\\.([0-9]{1,8})\\.([0-9]{1,8})(?:-(dev|alpha|beta|rc)(?:\\.([0-9]{1,8}))?)?");

    public UpdatePolicy {
        ignore = ignore.stream().map(UpdatePolicy::normalize).distinct().toList();
    }

    public static String normalize(String tag) { return tag.startsWith("v") ? tag.substring(1) : tag; }

    public UpdatePolicy withIgnore(List<String> versions) {
        return new UpdatePolicy(enabled, channel, startupDelaySeconds, intervalHours, notifyAdmins, joinRefreshMinutes, remindHours, versions);
    }

    void validate(String file, String prefix) throws ConfigException {
        Settings.between(file, prefix + "startup-delay-seconds", startupDelaySeconds, 1, 3600);
        Settings.between(file, prefix + "interval-hours", intervalHours, 1, 720);
        Settings.between(file, prefix + "join-refresh-minutes", joinRefreshMinutes, 0, 43200);
        Settings.between(file, prefix + "remind-hours", remindHours, 0, 720);
        Settings.require(channel != Channel.DEV, file, prefix + "channel", "请选择 AUTO、STABLE、RC、BETA 或 ALPHA");
        for (String tag : ignore) {
            Settings.require(!tag.startsWith("v") && VERSION.matcher(tag).matches(), file, prefix + "ignore", "请填写版本号，例如 1.0.0-beta.3");
        }
    }
}
