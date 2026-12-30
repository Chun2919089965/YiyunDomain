/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.service;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.mail.SideEffects;
import cn.chlchun.yiyundomain.core.model.RoleBook;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/// 领地数据的存储端口，由 `yiyundomain-storage` 实现。
public interface DomainStore {

    /// 启动时加载全部领地（包括归档的）。
    List<DomainRecord> loadAll() throws StoreException;

    /// 重新读取其中几块领地。不存在的不在结果里。
    default List<DomainRecord> load(Collection<DomainId> ids) throws StoreException {
        return loadAll().stream().filter(record -> ids.contains(record.domain().id())).toList();
    }

    /// 加载玩家改过的身份。
    ///
    /// @param owners 只加载这些玩家的；为空时加载全部
    default List<RoleBook> loadRoles(@Nullable Collection<UUID> owners) throws StoreException {
        return List.of();
    }

    /// 启动时加载收件箱、申请、模板和额度。
    default SideEffects loadMail() throws StoreException {
        return SideEffects.NONE;
    }

    default SideEffects loadMail(SideEffects.Scope scope) throws StoreException {
        return loadMail();
    }

    enum PaymentState {
        WITHDRAWING, COMMITTED, SETTLED, REFUND_PENDING, REFUNDED, UNCERTAIN, FAILED
    }

    default void reservePayments(List<Commit> commits) throws StoreException {
    }

    default void paymentState(UUID operation, int line, PaymentState state) throws StoreException {
    }

    /// 在**一个事务**里写入一次提交的全部内容。只在写线程上调用。
    ///
    /// @param before 修改前的快照，用来只写有变化的部分
    /// @throws ConflictException 数据库里的版本和 `before` 不一致，或名称已被占用，事务已回滚
    /// @throws StoreException    写入失败；结果不明时不能推定已回滚
    void commit(DomainSnapshot before, Commit commit) throws StoreException, ConflictException;

    /// 一组中的一次提交。
    ///
    /// @param before 这次提交之前的快照，也就是上一次提交的结果
    record Step(DomainSnapshot before, Commit commit) {
    }

    /// 一个事务里最多写几次提交；1 表示不支持 [#commitAll]。
    default int maxGroup() {
        return 1;
    }

    /// 在**一个事务**里依次写入几次提交：要么全部写入，要么全部不写。
    default void commitAll(List<Step> steps) throws StoreException, ConflictException {
        for (Step step : steps) {
            commit(step.before(), step.commit());
        }
    }

    /// 其他服务器已经改过同一块领地，或者占用了同一个名称。
    final class ConflictException extends Exception {

        private static final long serialVersionUID = 1L;

        private final transient List<DomainId> domains;
        private final @Nullable String name;
        private final transient Set<UUID> owners;

        /// @param domains 冲突的领地；名称冲突时是占用名称的那块
        /// @param name    冲突的名称；版本冲突时为空
        public ConflictException(List<DomainId> domains, @Nullable String name) {
            super(name == null ? "版本冲突: " + domains : "名称已被占用: " + name);
            this.domains = List.copyOf(domains);
            this.name = name;
            this.owners = Set.of();
        }

        /// 这些玩家的身份在别的服务器上改过。
        public ConflictException(Set<UUID> owners) {
            super("身份的版本冲突: " + owners);
            this.domains = List.of();
            this.name = null;
            this.owners = Set.copyOf(owners);
        }

        public Set<UUID> owners() {
            return owners;
        }

        public List<DomainId> domains() {
            return domains;
        }

        public @Nullable String name() {
            return name;
        }
    }

    /// 存储失败。
    final class StoreException extends Exception {
        private static final long serialVersionUID = 1L;

        private final boolean uncertain;

        public StoreException(String message, @Nullable Throwable cause) {
            this(message, cause, false);
        }

        public StoreException(String message, @Nullable Throwable cause, boolean uncertain) {
            super(message, cause);
            this.uncertain = uncertain;
        }

        public boolean uncertain() {
            return uncertain;
        }
    }
}
