/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

/// 领地内的一个精确位置（传送点）。世界由所属领地决定。
public record Position(double x, double y, double z, float yaw, float pitch) {
}
