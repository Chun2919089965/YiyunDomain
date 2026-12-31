/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.core.model.RoleId;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.permission.Presets;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Input;
import cn.chlchun.yiyundomain.paper.ui.OptionPicker;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.View;
import cn.chlchun.yiyundomain.storage.HistoryStore;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/// 按名字打开页面，用于预览、命令和附属插件。
public final class Pages {

    /// @param needsDomain 是否需要指定领地
    public record Entry(String id, boolean needsDomain, Function<Subject, Page> factory) {

        /// 除了领地还需要成员、身份或申请，只能从其他页面进入。
        public boolean needsMore() {
            return switch (id) {
                case "management", "member", "add_member", "role", "presets", "preset", "request", "confirm", "players", "icons",
                     "save_template", "options", "draft_exit", "admin_details" -> true;
                default -> false;
            };
        }
    }

    /// 打开页面时的参数。
    ///
    /// @param domain  领地；不需要时传入任意值
    /// @param player  页面上的另一名玩家，例如要查看的成员
    /// @param role    要查看的身份
    /// @param request 要查看的申请
    public record Subject(DomainId domain, UUID player, RoleId role, UUID request) {
    }

    private static final Map<String, Entry> ALL = new LinkedHashMap<>();

    static {
        page("main", _ -> new MainPage());
        page("options", _ -> new OptionPicker(text("ui.domains.sort"), Icons.SORT, new Input.Choice(List.of(
                new Input.Option("name", text("ui.domains.sort.name")), new Input.Option("area", text("ui.domains.sort.area")),
                new Input.Option("inactive", text("ui.domains.sort.inactive")))), "area", (view, _) -> view.back()));
        page("teams", _ -> new TeamsPage());
        page("management", subject -> new ManagementPage(subject.role()));
        page("bypass", _ -> new BypassPage());
        page("bypass_custom", _ -> new BypassPage(true));
        page("groups", _ -> new GroupsPage());
        page("access", _ -> new AccessPage());
        page("grant", _ -> new GrantPage());
        page("grants", _ -> new GrantsPage());
        page("domains", _ -> new DomainsPage(DomainsPage.Filter.OWNED));
        domain("domain", s -> new ManagePage(s.domain()));
        domain("more", s -> new MorePage(s.domain()));
        domain("regions", s -> new RegionsPage(s.domain()));
        domain("members", s -> new MembersPage(s.domain()));
        domain("member", s -> new MemberPage(s.domain(), s.player()));
        domain("add_member", s -> new AddMemberPage(s.domain(), s.player()));
        page("players", _ -> new PlayerPicker(text("ui.members.add"), _ -> true, (view, _) -> view.back()));
        page("roles", _ -> new RolesPage());
        page("role", s -> new RolePage(s.role()));
        page("create_role", _ -> new CreateRolePage());
        domain("rules", s -> new RulesPage(s.domain(), new RuleSubject.Guest()));
        domain("category", s -> new CategoryPage(new RuleTarget.InDomain(s.domain(), new RuleSubject.Guest()), FlagKey.builtin("container")));
        domain("presets", s -> new PresetsPage(s.domain(), new RuleSubject.Guest()));
        domain("preset", s -> new PresetPage(s.domain(), new RuleSubject.Guest(), text("preset.farm"),
                Icon.of("minecraft:wheat"), Objects.requireNonNull(Presets.find("farm")).rules()));
        page("templates", _ -> new TemplatesPage());
        page("save_template", _ -> new SaveTemplatePage(Presets.TENANT.rules()));
        domain("appearance", s -> new AppearancePage(s.domain()));
        domain("webmap", subject -> new MapPage(subject.domain()));
        page("icons", _ -> new IconPage((view, _) -> view.back()));
        domain("subdomains", s -> new SubdomainsPage(s.domain()));
        domain("child", subject -> new ChildPage(subject.domain()));
        domain("floors", subject -> new FloorsPage(subject.domain()));
        page("create", _ -> new CreatePage());
        page("edit", _ -> new EditPage());
        page("draft_exit", _ -> new DraftExitPage(text("ui.regions.staged"), text("ui.draft_exit.save"), View::back,
                text("ui.draft_exit.all"), View::back));
        domain("sell", s -> new SellPage(s.domain()));
        domain("rent_out", s -> new RentOutPage(s.domain()));
        domain("offer", s -> new OfferPage(s.domain()));
        page("market", _ -> new MarketPage(true));
        page("invoices", _ -> new InvoicesPage(List.of(), List.of()));
        domain("lease", s -> new LeasePage(s.domain()));
        domain("upkeep", s -> new UpkeepPage(s.domain()));
        domain("join", s -> new JoinPage(s.domain()));
        domain("ask", s -> new AskPage(s.domain()));
        page("inbox", _ -> new InboxPage());
        page("request", s -> new RequestPage(s.request()));
        page("nearby", _ -> new NearbyPage());
        page("preferences", _ -> new PreferencesPage());
        page("admin", _ -> new AdminPage());
        page("admin_health", _ -> new AdminHealthPage());
        page("admin_finance", _ -> new AdminFinancePage());
        page("admin_backups", _ -> new AdminBackupsPage());
        page("admin_details", _ -> new AdminDetailsPage(text("ui.admin_details.title"), List.of()));
        domain("simulation", subject -> new SimulationPage(subject.domain(), subject.player()));
        domain("admin_domain", s -> new AdminDomainPage(s.domain()));
        page("servers", _ -> new ServersPage());
        domain("history", s -> new HistoryPage(s.domain(), List.of(
                new HistoryStore.Line(UUID.randomUUID(), Instant.now().minusSeconds(3600), "Alex", "rename", new ServerId("creative"),
                        Actor.Mode.REMOTE, Set.of(HistoryStore.Topic.LOOK), true),
                new HistoryStore.Line(UUID.randomUUID(), Instant.now().minusSeconds(90_000), "system", "create", new ServerId("preview"),
                        Actor.Mode.LOCAL, Set.of(), false))));
        page("confirm", _ -> new ConfirmPage(text("ui.more.delete"), List.of(text("ui.more.delete.subdomains", arg("count", 2))),
                text("ui.more.delete"), View::back));
    }

    private Pages() {
    }

    private static void page(String id, Function<Subject, Page> factory) {
        ALL.put(id, new Entry(id, false, factory));
    }

    private static void domain(String id, Function<Subject, Page> factory) {
        ALL.put(id, new Entry(id, true, factory));
    }

    public static Collection<Entry> all() {
        return Collections.unmodifiableCollection(ALL.values());
    }

    /// 不需要指定领地的页面。
    public static Page of(String id) {
        return of(id, new DomainId(new UUID(0, 0)));
    }

    /// 只需要领地的页面。
    public static Page of(String id, DomainId domain) {
        UUID none = new UUID(0, 0);
        return Objects.requireNonNull(ALL.get(id), id).factory().apply(new Subject(domain, none, RoleId.VISITOR, none));
    }

    public static Page preview(Entry entry, Subject subject, String variant, cn.chlchun.yiyundomain.paper.ui.View view) {
        if (variant.isEmpty()) { return entry.factory().apply(subject); }
        return switch (entry.id()) {
            case "grant" -> GrantPage.preview(subject, variant, view);
            case "access" -> new AccessPage(subject.domain());
            case "teams" -> TeamsPage.preview(view, variant);
            case "grants" -> GrantsPage.preview(variant, view);
            case "templates" -> new TemplatesPage(variant.equals("builtin"));
            case "groups" -> variant.equals("membership") ? new GroupMembershipPage(subject.domain()) : GroupsPage.preview(view, variant);
            default -> entry.factory().apply(subject);
        };
    }

    public static boolean menuTarget(String id) {
        Entry entry = find(id);
        return entry != null && !entry.needsDomain() && !entry.needsMore() && !id.equals("invoices");
    }

    public static @Nullable Entry find(String id) {
        return ALL.get(id);
    }
}
