package cn.chlchun.yiyundomain.api;

public enum Management {
    MEMBER_ADD, MEMBER_REMOVE, MEMBER_ROLE, MEMBER_TEMPORARY, INVITE, REQUEST,
    RULE_GUEST, RULE_ENVIRONMENT, RULE_MEMBER, TELEPORT, APPEARANCE, SETTINGS,
    HISTORY, CHILD_CREATE, CHILD_EDIT;

    public String key() { return name().toLowerCase(java.util.Locale.ROOT).replace('_', '.'); }

    public static Management parse(String key) {
        return valueOf(key.toUpperCase(java.util.Locale.ROOT).replace('.', '_'));
    }
}
