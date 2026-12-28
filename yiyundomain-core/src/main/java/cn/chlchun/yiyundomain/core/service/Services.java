/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import java.time.Instant;

/// 全部领地服务。
public record Services(
        DomainService domains,
        SaleService sales,
        RentalService rentals,
        UpkeepService upkeep,
        InactivityService inactivity,
        MailService mail,
        TemplateService templates,
        RoleService roles,
        RelocationService relocation) {

    public static Services create(DomainService domains, Instant startedAt) {
        Services services = new Services(domains, new SaleService(domains), new RentalService(domains),
                new UpkeepService(domains, startedAt), new InactivityService(domains), new MailService(domains),
                new TemplateService(domains), new RoleService(domains), new RelocationService(domains));
        domains.services(services);
        return services;
    }
}
