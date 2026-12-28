package cn.chlchun.yiyundomain.paper.ui.page;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Money;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.Page;
import cn.chlchun.yiyundomain.paper.ui.Screen;
import cn.chlchun.yiyundomain.paper.ui.View;
import cn.chlchun.yiyundomain.storage.HistoryStore;
import java.util.List;
import net.kyori.adventure.text.Component;

final class InvoicesPage extends Page {
    private static final int BATCH = 100;
    private final List<HistoryStore.Invoice> invoices;
    private final int offset;

    InvoicesPage(List<HistoryStore.Invoice> invoices, int offset) {
        this.invoices = List.copyOf(invoices);
        this.offset = offset;
    }

    static void open(View view, int offset, boolean replace) {
        view.act((platform, player) -> platform.schedulers().io("读取租约账单", () -> {
            List<HistoryStore.Invoice> lines = platform.history().invoices(player.getUniqueId(), offset, BATCH + 1);
            platform.schedulers().entity(player, () -> {
                InvoicesPage page = new InvoicesPage(lines, offset);
                if (replace) {
                    view.replace(page);
                } else {
                    view.open(page);
                }
            });
        }));
    }

    @Override
    public String id() {
        return "invoices";
    }

    @Override
    public Screen render(View view) {
        Screen.Builder screen = Screen.of(this, text("ui.invoices.title"), Icons.SALE).list(text("ui.invoices.empty"));
        screen.info(text("ui.invoices.help"));
        screen.button("newer", Icons.UNDO).blocked(offset == 0 ? text("ui.invoices.first") : null)
                .on((current, _) -> open(current, Math.max(0, offset - BATCH), true));
        screen.button("older", Icons.TIME).blocked(invoices.size() <= BATCH ? text("ui.invoices.last") : null)
                .on((current, _) -> open(current, offset + BATCH, true));
        screen.rows(invoices.stream().limit(BATCH).toList(), (row, invoice) -> {
            boolean paying = view.player().equals(invoice.tenant());
            Screen.Builder.Item entry = row.entry("invoice_" + invoice.contract() + "_" + invoice.number(), Icons.RENT,
                    text(paying ? "ui.invoices.paid" : "ui.invoices.received", arg("name", invoice.name()),
                            arg("number", invoice.number()), arg("amount", view.money(Money.fromMinor(invoice.amountMinor())))))
                    .line("ui.lease.contract", Component.text(invoice.contract().toString()))
                    .line("ui.invoices.counterparty", Component.text(view.name(paying ? invoice.payee() : invoice.tenant())))
                    .line("ui.invoices.from", Component.text(invoice.from().toString()))
                    .line("ui.invoices.until", Component.text(invoice.until().toString()))
                    .line("ui.invoices.status", invoice.status() != null ? Component.text(invoice.status())
                            : text(invoice.amountMinor() == 0 ? "ui.invoices.free" : "ui.invoices.unknown"));
            if (invoice.endedBy() != null) {
                entry.line("ui.invoices.end", Texts.action(invoice.endedBy()));
            }
        });
        return screen.build();
    }
}
