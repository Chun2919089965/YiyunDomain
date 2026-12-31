package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.service.DomainStore.PaymentState;
import cn.chlchun.yiyundomain.paper.ui.Icon;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import cn.chlchun.yiyundomain.storage.StorageDiagnostics;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;

final class AdminFinancePage extends AdminReportPage<AdminFinancePage.Ledger> {
    private static final int BATCH = 14;
    record Ledger(StorageDiagnostics.Finance finance, int offset, int locks) { }

    @Override public String id() { return "admin_finance"; }
    @Override protected void refresh(View view) { read(view, 0); }

    private void read(View view, int offset) {
        load(view, "finance", 350, platform -> () -> {
            var diagnostics = new StorageDiagnostics(platform.database());
            var finance = diagnostics.finance(offset, BATCH + 1);
            return new Ledger(finance, offset, platform.journal().pending().size());
        });
    }

    @Override protected Component completion(View view, Ledger report) {
        return text("ui.finance.summary", arg("count", report.finance().pending()), arg("page", report.offset() / BATCH + 1));
    }

    @Override protected void contents(View view, Screen.Builder screen) {
        screen.info(text("ui.admin.review"));
        screen.list(text(loading() ? "ui.report.busy" : result == null ? "ui.report.idle" : "ui.finance.empty"));
        int start = result == null ? 0 : result.offset();
        var previous = screen.button("newer", Icons.UNDO).blocked(loading() ? text("ui.report.busy") : start == 0 ? text("ui.finance.first") : null)
                .on((next, _) -> read(next, start - BATCH));
        var more = screen.button("older", Icons.REDO).blocked(loading() ? text("ui.report.busy") : result == null || result.finance().lines().size() <= BATCH
                ? text("ui.finance.last") : null).on((next, _) -> read(next, start + BATCH));
        var pending = screen.button("pending", Icons.SALE);
        var escrow = screen.button("escrow", Icons.RENT);
        var locks = screen.button("locks", Icons.HELP);
        if (result == null) {
            var reason = text(loading() ? "ui.report.busy" : "ui.report.idle");
            pending.blocked(reason);
            escrow.blocked(reason);
            locks.blocked(reason);
            return;
        }
        var finance = result.finance();
        var summary = completion(view, result);
        previous.line(summary);
        more.line(summary);
        screen.info(summary);
        var totals = text("ui.admin.pending", arg("database", finance.dialect().name()), arg("count", finance.pending()),
                arg("outbox", finance.unpublished()), arg("locks", result.locks()));
        var deposits = text("ui.admin.escrow", arg("count", finance.escrow().contracts()), arg("amount", finance.escrow().deposits().amount().toPlainString()));
        var incidents = text("ui.finance.locks", arg("count", result.locks()));
        var details = List.of(totals, deposits, incidents, text("ui.admin.review"));
        pending.line(totals);
        escrow.line(deposits);
        locks.line(incidents).line(text("ui.admin.review"));
        for (var item : List.of(pending, escrow, locks)) {
            item.blocked(loading() ? text("ui.report.busy") : null).opens(() -> new AdminDetailsPage(text("ui.admin_finance.title"), details));
        }
        int row = 0;
        for (var payment : finance.lines().stream().limit(BATCH).toList()) {
            var label = text("ui.finance.line", arg("state", text("ui.finance." + payment.state().name().toLowerCase(Locale.ROOT))),
                    arg("amount", payment.amount().amount().toPlainString()));
            var lines = List.of(text("ui.finance.kind", arg("kind", payment.kind()), arg("fee", payment.fee().amount().toPlainString())),
                    text("ui.finance.domain", arg("id", payment.domain())), text("ui.finance.operation", arg("id", payment.operation()), arg("line", payment.line())),
                    text("ui.finance.parties", arg("payer", payment.payer() == null ? "-" : view.name(payment.payer())),
                            arg("payee", payment.payee() == null ? "-" : view.name(payment.payee()))), time(payment.updated()));
            var item = screen.entry("payment_" + row++, Icon.of(payment.state() == PaymentState.UNCERTAIN ? "RED_DYE" : "GOLD_INGOT"), label);
            lines.forEach(item::line);
            item.blocked(loading() ? text("ui.report.busy") : null).opens(() -> new AdminDetailsPage(label, lines));
        }
    }
}
