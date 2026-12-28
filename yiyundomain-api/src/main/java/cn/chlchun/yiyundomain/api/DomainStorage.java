/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import java.util.Optional;
import javax.sql.DataSource;

/// 共用本体的数据库。
public interface DomainStorage {

    /// 本体的连接池，用来建附属自己的表，表名必须是 `yiyundomain_<附属名>_<表名>`。
    ///
    /// 用完立即关闭 `Connection`，不要关闭连接池，也不要直接修改本体的表。SQLite 只有一个连接，占用期间本体不能保存。
    ///
    /// @return 服主在 `advanced/settings.yml` 中关闭了 `addons.share-database` 时为空
    Optional<DataSource> dataSource();
}
