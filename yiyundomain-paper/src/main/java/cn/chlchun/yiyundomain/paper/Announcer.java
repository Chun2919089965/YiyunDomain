/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper;

import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.mail.InboxEntry;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.service.Commit;
import cn.chlchun.yiyundomain.core.service.DomainWriter;
import cn.chlchun.yiyundomain.core.snapshot.ChangeSet;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.text.Texts;
import java.time.Instant;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/// 收件箱有新内容时提醒在线的玩家。在写线程上调用，只负责安排任务。
final class Announcer implements DomainWriter.CommitListener, DomainWriter.ReplicationListener {

    private final YiyunDomainPlatform platform;

    Announcer(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    @Override
    public void committed(DomainSnapshot before, DomainSnapshot after, Commit commit) {
        announce(commit.effects());
    }

    /// 在其他服产生的通知，收件人可能正好在本服。
    @Override
    public void replicated(DomainSnapshot before, DomainSnapshot after, ChangeSet changes, SideEffects effects) {
        announce(effects);
    }

    private void announce(SideEffects effects) {
        Instant now = Instant.now();
        for (InboxEntry entry : effects.inbox()) {
            Player player = entry.read() ? null : Bukkit.getPlayer(entry.player());
            // 标为已处理的旧条目也会写回来，只提醒刚创建的。
            if (player == null || entry.createdAt().isBefore(now.minusSeconds(30))) {
                continue;
            }
            Component notice = Texts.notice(platform, entry.notice(), now);
            boolean actionable = entry.request() != null || entry.offer() != null;
            platform.schedulers().entity(player, () -> {
                platform.messages().send(player, notice.append(Component.space())
                        .append(text(actionable ? "button.handle" : "button.inbox").clickEvent(ClickEvent.runCommand("/yd inbox"))));
                Key sound = Key.key("minecraft", "block.note_block.bell");
                player.playSound(Sound.sound(sound, Sound.Source.MASTER, 0.6f, 1.2f), Sound.Emitter.self());
            });
        }
    }
}
