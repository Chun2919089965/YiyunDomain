CREATE TABLE yiyundomain_domain (
    id BINARY(16) NOT NULL PRIMARY KEY,
    name VARCHAR(64) NOT NULL,
    name_key VARCHAR(64) NOT NULL,
    display_name MEDIUMTEXT NULL,
    owner BINARY(16) NOT NULL,
    owner_since BIGINT NOT NULL,
    server_id VARCHAR(64) NOT NULL,
    world_id BINARY(16) NOT NULL,
    next_region_id INT NOT NULL CHECK (next_region_id > 1),
    is_flat SMALLINT NOT NULL CHECK (is_flat IN (0, 1)),
    footprint_area BIGINT NOT NULL CHECK (footprint_area > 0),
    parent_id BINARY(16) NULL,
    depth SMALLINT NOT NULL,
    state SMALLINT NOT NULL,
    freeze_reasons SMALLINT NOT NULL,
    archived_at BIGINT NULL,
    detached_from BINARY(16) NULL,
    tp_x DOUBLE NULL, tp_y DOUBLE NULL, tp_z DOUBLE NULL,
    tp_yaw REAL NULL, tp_pitch REAL NULL,
    appearance MEDIUMTEXT NOT NULL,
    inherit_members SMALLINT NOT NULL CHECK (inherit_members IN (0, 1)),
    inherit_rules SMALLINT NOT NULL CHECK (inherit_rules IN (0, 1)),
    version BIGINT NOT NULL,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    CHECK (version >= 0 AND depth >= 0 AND parent_id <> id),
    CHECK ((parent_id IS NULL AND depth = 0) OR (parent_id IS NOT NULL AND depth > 0)),
    CHECK ((state = 0 AND freeze_reasons = 0 AND archived_at IS NULL)
        OR (state = 1 AND freeze_reasons > 0 AND archived_at IS NULL)
        OR (state = 2 AND archived_at IS NOT NULL)),
    CHECK ((tp_x IS NULL AND tp_y IS NULL AND tp_z IS NULL AND tp_yaw IS NULL AND tp_pitch IS NULL)
        OR (tp_x IS NOT NULL AND tp_y IS NOT NULL AND tp_z IS NOT NULL AND tp_yaw IS NOT NULL AND tp_pitch IS NOT NULL)),
    CONSTRAINT yiyundomain_domain_name UNIQUE (name_key)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE INDEX yiyundomain_domain_owner ON yiyundomain_domain (owner);

CREATE TABLE yiyundomain_region (
    domain_id BINARY(16) NOT NULL,
    region_id INT NOT NULL CHECK (region_id > 0),
    name VARCHAR(64) NOT NULL,
    sort_order SMALLINT NOT NULL CHECK (sort_order >= 0),
    min_x INT NOT NULL, min_y INT NOT NULL, min_z INT NOT NULL,
    max_x INT NOT NULL, max_y INT NOT NULL, max_z INT NOT NULL,
    PRIMARY KEY (domain_id, region_id),
    CHECK (min_x <= max_x AND min_y <= max_y AND min_z <= max_z),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_domain(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_domain_group (
    id BINARY(16) NOT NULL PRIMARY KEY,
    owner BINARY(16) NOT NULL,
    name VARCHAR(64) NOT NULL,
    version BIGINT NOT NULL CHECK (version > 0),
    UNIQUE (owner, name)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_group_link (
    group_id BINARY(16) NOT NULL,
    domain_id BINARY(16) NOT NULL,
    PRIMARY KEY (group_id, domain_id),
    FOREIGN KEY (group_id) REFERENCES yiyundomain_domain_group(id) ON DELETE CASCADE,
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_domain(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE INDEX yiyundomain_group_domain ON yiyundomain_group_link (domain_id, group_id);

CREATE TABLE yiyundomain_flag (
    id INT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    flag_key VARCHAR(96) NOT NULL UNIQUE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_domain_rule (
    domain_id BINARY(16) NOT NULL,
    subject_type SMALLINT NOT NULL CHECK (subject_type IN (0, 1)),
    flag_id INT NOT NULL,
    value SMALLINT NOT NULL CHECK (value IN (0, 1)),
    PRIMARY KEY (domain_id, subject_type, flag_id),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_domain(id) ON DELETE CASCADE,
    FOREIGN KEY (flag_id) REFERENCES yiyundomain_flag(id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_role_book (
    owner BINARY(16) NOT NULL PRIMARY KEY,
    version BIGINT NOT NULL CHECK (version > 0),
    newcomer VARCHAR(64) NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_role (
    owner BINARY(16) NOT NULL,
    role_id VARCHAR(64) NOT NULL,
    sort_order INT NOT NULL,
    name VARCHAR(128) NOT NULL,
    icon MEDIUMTEXT NOT NULL,
    PRIMARY KEY (owner, role_id),
    FOREIGN KEY (owner) REFERENCES yiyundomain_role_book(owner) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_role_rule (
    owner BINARY(16) NOT NULL,
    role_id VARCHAR(64) NOT NULL,
    flag_id INT NOT NULL,
    value SMALLINT NOT NULL CHECK (value IN (0, 1)),
    PRIMARY KEY (owner, role_id, flag_id),
    FOREIGN KEY (owner, role_id) REFERENCES yiyundomain_role(owner, role_id) ON DELETE CASCADE,
    FOREIGN KEY (flag_id) REFERENCES yiyundomain_flag(id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_member (
    domain_id BINARY(16) NOT NULL,
    player_id BINARY(16) NOT NULL,
    role_id VARCHAR(64) NULL,
    manager SMALLINT NOT NULL CHECK (manager IN (0, 1)),
    joined_at BIGINT NOT NULL,
    expires_at BIGINT NULL,
    PRIMARY KEY (domain_id, player_id),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_domain(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_member_rule (
    domain_id BINARY(16) NOT NULL,
    player_id BINARY(16) NOT NULL,
    flag_id INT NOT NULL,
    value SMALLINT NOT NULL CHECK (value IN (0, 1)),
    PRIMARY KEY (domain_id, player_id, flag_id),
    FOREIGN KEY (domain_id, player_id) REFERENCES yiyundomain_member(domain_id, player_id) ON DELETE CASCADE,
    FOREIGN KEY (flag_id) REFERENCES yiyundomain_flag(id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_attachment (
    domain_id BINARY(16) NOT NULL,
    namespace VARCHAR(64) NOT NULL,
    data_key VARCHAR(64) NOT NULL,
    data_value MEDIUMTEXT NOT NULL,
    PRIMARY KEY (domain_id, namespace, data_key),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_domain(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_market_listing (
    domain_id BINARY(16) NOT NULL PRIMARY KEY,
    listing_id BINARY(16) NOT NULL UNIQUE,
    listed_at BIGINT NOT NULL,
    deadline BIGINT NULL,
    target_id BINARY(16) NULL,
    CHECK (deadline IS NULL OR deadline > listed_at),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_domain(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_rental (
    domain_id BINARY(16) NOT NULL PRIMARY KEY,
    price_minor BIGINT NOT NULL CHECK (price_minor >= 0),
    period_seconds BIGINT NOT NULL,
    max_periods INT NOT NULL,
    auto_renew_allowed SMALLINT NOT NULL CHECK (auto_renew_allowed IN (0, 1)),
    tenant_preset BINARY(16) NULL,
    tenant_member_cap INT NOT NULL,
    auto_relist SMALLINT NOT NULL CHECK (auto_relist IN (0, 1)),
    minimum_periods INT NOT NULL,
    contract_periods INT NOT NULL,
    stop_at BIGINT NULL,
    renewable SMALLINT NOT NULL CHECK (renewable IN (0, 1)),
    grace_seconds BIGINT NOT NULL CHECK (grace_seconds >= 0),
    move_out_seconds BIGINT NOT NULL CHECK (move_out_seconds >= 0),
    refund_on_quit SMALLINT NOT NULL CHECK (refund_on_quit IN (0, 1)),
    deposit_minor BIGINT NOT NULL CHECK (deposit_minor >= 0),
    compensation_minor BIGINT NOT NULL CHECK (compensation_minor >= 0),
    reclaim_allowed SMALLINT NOT NULL CHECK (reclaim_allowed IN (0, 1)),
    CHECK (period_seconds > 0 AND max_periods >= minimum_periods AND minimum_periods > 0 AND tenant_member_cap >= 0),
    CHECK (contract_periods = 0 OR contract_periods >= minimum_periods),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_market_listing(domain_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_lease_contract (
    id BINARY(16) NOT NULL PRIMARY KEY,
    listing_id BINARY(16) NOT NULL,
    domain_id BINARY(16) NOT NULL,
    domain_name VARCHAR(255) NOT NULL,
    landlord_id BINARY(16) NOT NULL,
    tenant_id BINARY(16) NOT NULL,
    started_at BIGINT NOT NULL,
    price_minor BIGINT NOT NULL CHECK (price_minor >= 0),
    period_seconds BIGINT NOT NULL CHECK (period_seconds > 0),
    max_periods INT NOT NULL,
    ends_by BIGINT NULL,
    renewable SMALLINT NOT NULL,
    auto_renew_allowed SMALLINT NOT NULL,
    member_cap INT NOT NULL,
    grace_seconds BIGINT NOT NULL,
    move_out_seconds BIGINT NOT NULL,
    refund_on_quit SMALLINT NOT NULL,
    deposit_minor BIGINT NOT NULL CHECK (deposit_minor >= 0),
    compensation_minor BIGINT NOT NULL CHECK (compensation_minor >= 0),
    reclaim_allowed SMALLINT NOT NULL CHECK (reclaim_allowed IN (0, 1)),
    deposit_operation BINARY(16) NULL,
    release_operation BINARY(16) NULL,
    ended_at BIGINT NULL,
    end_reason VARCHAR(64) NULL,
    CHECK ((deposit_minor = 0 AND deposit_operation IS NULL AND release_operation IS NULL) OR
           (deposit_minor > 0 AND deposit_operation IS NOT NULL AND ((ended_at IS NULL AND release_operation IS NULL) OR
           (ended_at IS NOT NULL AND release_operation IS NOT NULL)))),
    CHECK ((ended_at IS NULL AND end_reason IS NULL) OR (ended_at IS NOT NULL AND end_reason IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
CREATE INDEX yiyundomain_contract_ended ON yiyundomain_lease_contract (ended_at);
CREATE INDEX yiyundomain_contract_domain ON yiyundomain_lease_contract (domain_id, started_at);
CREATE INDEX yiyundomain_contract_tenant ON yiyundomain_lease_contract (tenant_id, started_at);
CREATE INDEX yiyundomain_contract_landlord ON yiyundomain_lease_contract (landlord_id, started_at);

CREATE TABLE yiyundomain_lease_invoice (
    contract_id BINARY(16) NOT NULL,
    invoice_no INT NOT NULL CHECK (invoice_no > 0),
    operation_id BINARY(16) NOT NULL,
    payee_id BINARY(16) NOT NULL,
    created_at BIGINT NOT NULL,
    period_start BIGINT NOT NULL,
    period_end BIGINT NOT NULL,
    amount_minor BIGINT NOT NULL CHECK (amount_minor >= 0),
    PRIMARY KEY (contract_id, invoice_no),
    CHECK (period_end > period_start),
    FOREIGN KEY (contract_id) REFERENCES yiyundomain_lease_contract(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE INDEX yiyundomain_invoice_payee ON yiyundomain_lease_invoice (payee_id, created_at);

CREATE TABLE yiyundomain_lease (
    domain_id BINARY(16) NOT NULL PRIMARY KEY,
    tenant_id BINARY(16) NOT NULL,
    started_at BIGINT NOT NULL,
    expires_at BIGINT NOT NULL,
    auto_renew SMALLINT NOT NULL CHECK (auto_renew IN (0, 1)),
    grace_until BIGINT NULL,
    contract_id BINARY(16) NOT NULL UNIQUE,
    invoice_no INT NOT NULL CHECK (invoice_no > 0),
    budget_minor BIGINT NULL CHECK (budget_minor >= 0),
    reserve_minor BIGINT NOT NULL CHECK (reserve_minor >= 0),
    move_out_until BIGINT NULL,
    CHECK (move_out_until IS NULL OR (auto_renew = 0 AND grace_until IS NULL)),
    CHECK (expires_at > started_at),
    FOREIGN KEY (contract_id) REFERENCES yiyundomain_lease_contract(id),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_rental(domain_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_lease_guest (
    domain_id BINARY(16) NOT NULL,
    player_id BINARY(16) NOT NULL,
    PRIMARY KEY (domain_id, player_id),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_lease(domain_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_lease_rule (
    domain_id BINARY(16) NOT NULL,
    flag_id INT NOT NULL,
    value SMALLINT NOT NULL CHECK (value IN (0, 1)),
    PRIMARY KEY (domain_id, flag_id),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_lease(domain_id) ON DELETE CASCADE,
    FOREIGN KEY (flag_id) REFERENCES yiyundomain_flag(id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_player (
    id BINARY(16) NOT NULL PRIMARY KEY,
    last_name VARCHAR(32) NOT NULL,
    last_seen BIGINT NOT NULL,
    locale VARCHAR(16) NULL,
    preferences MEDIUMTEXT NULL,
    tier VARCHAR(64) NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_operation (
    id BINARY(16) NOT NULL PRIMARY KEY,
    actor_id BINARY(16) NULL,
    actor_name VARCHAR(128) NOT NULL,
    action VARCHAR(64) NOT NULL,
    plugin_name VARCHAR(128) NULL,
    origin_server VARCHAR(64) NOT NULL,
    execution_server VARCHAR(64) NOT NULL,
    mode VARCHAR(16) NOT NULL,
    created_at BIGINT NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
CREATE INDEX yiyundomain_operation_actor ON yiyundomain_operation (actor_id, created_at, id);
CREATE INDEX yiyundomain_operation_time ON yiyundomain_operation (created_at, id);

CREATE TABLE yiyundomain_history (
    id BINARY(16) NOT NULL PRIMARY KEY,
    operation_id BINARY(16) NOT NULL,
    domain_id BINARY(16) NOT NULL,
    version BIGINT NOT NULL,
    created_at BIGINT NOT NULL,
    topics INT NOT NULL,
    reversible SMALLINT NOT NULL CHECK (reversible IN (0, 1)),
    codec SMALLINT NOT NULL CHECK (codec IN (0, 1)),
    payload_version SMALLINT NOT NULL,
    payload MEDIUMBLOB NOT NULL,
    FOREIGN KEY (operation_id) REFERENCES yiyundomain_operation(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
CREATE INDEX yiyundomain_history_operation ON yiyundomain_history (operation_id);
CREATE INDEX yiyundomain_history_domain ON yiyundomain_history (domain_id, created_at, version, id);
CREATE INDEX yiyundomain_history_created ON yiyundomain_history (created_at, version, id);

CREATE TABLE yiyundomain_payment (
    operation_id BINARY(16) NOT NULL,
    line_no INT NOT NULL CHECK (line_no >= 0),
    domain_id BINARY(16) NOT NULL,
    kind VARCHAR(64) NOT NULL,
    payer_id BINARY(16) NULL,
    payee_id BINARY(16) NULL,
    amount_minor BIGINT NOT NULL CHECK (amount_minor >= 0),
    fee_minor BIGINT NOT NULL,
    status VARCHAR(24) NOT NULL CHECK (status IN ('WITHDRAWING', 'COMMITTED', 'SETTLED', 'REFUND_PENDING', 'REFUNDED', 'UNCERTAIN', 'FAILED')),
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    CHECK (fee_minor >= 0 AND fee_minor <= amount_minor),
    PRIMARY KEY (operation_id, line_no)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
CREATE INDEX yiyundomain_payment_status ON yiyundomain_payment (status, updated_at);
CREATE INDEX yiyundomain_payment_domain ON yiyundomain_payment (domain_id, created_at);

CREATE TABLE yiyundomain_draft (
    player_id BINARY(16) NOT NULL,
    server_id VARCHAR(64) NOT NULL,
    kind SMALLINT NOT NULL,
    world_id BINARY(16) NOT NULL,
    domain_id BINARY(16) NULL,
    base_version BIGINT NOT NULL,
    min_x INT NOT NULL, min_y INT NOT NULL, min_z INT NOT NULL,
    max_x INT NOT NULL, max_y INT NOT NULL, max_z INT NOT NULL,
    updated_at BIGINT NOT NULL,
    workspace MEDIUMTEXT NULL,
    PRIMARY KEY (player_id, server_id, kind)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_sale (
    domain_id BINARY(16) NOT NULL PRIMARY KEY,
    price_minor BIGINT NOT NULL CHECK (price_minor >= 0),
    keep_members SMALLINT NOT NULL CHECK (keep_members IN (0, 1)),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_market_listing(domain_id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_upkeep (
    domain_id BINARY(16) NOT NULL PRIMARY KEY,
    next_charge_at BIGINT NULL,
    arrears_minor BIGINT NOT NULL CHECK (arrears_minor >= 0),
    arrears_since BIGINT NULL,
    exempt SMALLINT NOT NULL CHECK (exempt IN (0, 1)),
    CHECK ((arrears_minor = 0 AND arrears_since IS NULL) OR (arrears_minor > 0 AND arrears_since IS NOT NULL)),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_domain(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_template (
    id BINARY(16) NOT NULL PRIMARY KEY,
    owner BINARY(16) NOT NULL,
    name VARCHAR(64) NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
CREATE INDEX yiyundomain_template_owner ON yiyundomain_template (owner);

CREATE TABLE yiyundomain_template_rule (
    template_id BINARY(16) NOT NULL,
    flag_id INT NOT NULL,
    value SMALLINT NOT NULL CHECK (value IN (0, 1)),
    PRIMARY KEY (template_id, flag_id),
    FOREIGN KEY (template_id) REFERENCES yiyundomain_template(id) ON DELETE CASCADE,
    FOREIGN KEY (flag_id) REFERENCES yiyundomain_flag(id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_inbox (
    id BINARY(16) NOT NULL PRIMARY KEY,
    player_id BINARY(16) NOT NULL,
    payload MEDIUMTEXT NOT NULL,
    ref_type VARCHAR(16) NULL,
    ref_id BINARY(16) NULL,
    created_at BIGINT NOT NULL,
    is_read SMALLINT NOT NULL CHECK (is_read IN (0, 1)),
    CHECK ((ref_type IS NULL AND ref_id IS NULL) OR (ref_type IS NOT NULL AND ref_type IN ('request', 'offer') AND ref_id IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
CREATE INDEX yiyundomain_inbox_player ON yiyundomain_inbox (player_id, created_at);

CREATE TABLE yiyundomain_request (
    id BINARY(16) NOT NULL PRIMARY KEY,
    kind VARCHAR(16) NOT NULL,
    domain_id BINARY(16) NOT NULL,
    requester BINARY(16) NOT NULL,
    target_player BINARY(16) NULL,
    flag_key VARCHAR(96) NULL,
    message MEDIUMTEXT NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at BIGINT NOT NULL,
    expires_at BIGINT NOT NULL,
    resolved_by BINARY(16) NULL,
    resolved_at BIGINT NULL,
    CHECK (status IN ('PENDING', 'APPROVED', 'DENIED', 'EXPIRED', 'WITHDRAWN')),
    CHECK ((kind = 'INVITE' AND target_player IS NOT NULL AND flag_key IS NULL)
        OR (kind = 'JOIN' AND target_player IS NULL AND flag_key IS NULL)
        OR (kind = 'PERMISSION' AND target_player IS NULL AND flag_key IS NOT NULL))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
CREATE INDEX yiyundomain_request_domain ON yiyundomain_request (domain_id);

CREATE TABLE yiyundomain_server (
    id VARCHAR(64) NOT NULL PRIMARY KEY,
    display_name VARCHAR(64) NOT NULL,
    instance_id BINARY(16) NOT NULL,
    heartbeat BIGINT NOT NULL,
    connected SMALLINT NOT NULL CHECK (connected IN (0, 1)),
    protocol INT NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_world (
    server_id VARCHAR(64) NOT NULL,
    world_id BINARY(16) NOT NULL,
    name VARCHAR(128) NOT NULL,
    min_y INT NOT NULL,
    max_y INT NOT NULL,
    PRIMARY KEY (server_id, world_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_outbox (
    id BINARY(16) NOT NULL PRIMARY KEY,
    origin VARCHAR(64) NOT NULL,
    payload MEDIUMTEXT NOT NULL,
    created_at BIGINT NOT NULL,
    published_at BIGINT NULL,
    stream_seq BIGINT NULL CHECK (stream_seq > 0),
    UNIQUE (origin, stream_seq)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE INDEX yiyundomain_outbox_created ON yiyundomain_outbox (created_at, id);
CREATE INDEX yiyundomain_outbox_pending ON yiyundomain_outbox (origin, published_at, created_at, id);

CREATE TABLE yiyundomain_stream (
    origin VARCHAR(64) NOT NULL PRIMARY KEY,
    head BIGINT NOT NULL CHECK (head > 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_sync_cursor (
    consumer VARCHAR(64) NOT NULL,
    origin VARCHAR(64) NOT NULL,
    last_seq BIGINT NOT NULL CHECK (last_seq >= 0),
    PRIMARY KEY (consumer, origin)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_owner_guard (
    owner BINARY(16) NOT NULL PRIMARY KEY,
    revision BIGINT NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_ticket (
    player_id BINARY(16) NOT NULL PRIMARY KEY,
    id BINARY(16) NOT NULL,
    domain_id BINARY(16) NOT NULL,
    origin VARCHAR(64) NOT NULL,
    target VARCHAR(64) NOT NULL,
    action VARCHAR(16) NOT NULL,
    bypass SMALLINT NOT NULL CHECK (bypass IN (0, 1)),
    cost_minor BIGINT NOT NULL CHECK (cost_minor >= 0),
    expires_at BIGINT NOT NULL,
    UNIQUE (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;
CREATE INDEX yiyundomain_ticket_expires ON yiyundomain_ticket (expires_at);

CREATE TABLE yiyundomain_quota (
    player_id BINARY(16) NOT NULL PRIMARY KEY,
    domains INT NOT NULL,
    area BIGINT NOT NULL
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_spent (
    domain_id BINARY(16) NOT NULL PRIMARY KEY,
    amount_minor BIGINT NOT NULL CHECK (amount_minor >= 0),
    FOREIGN KEY (domain_id) REFERENCES yiyundomain_domain(id) ON DELETE CASCADE
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_payment_review (
    operation_id BINARY(16) NOT NULL,
    line_no INTEGER NOT NULL,
    recorded_status VARCHAR(24) NOT NULL,
    recorded_at BIGINT NOT NULL,
    reviewer VARCHAR(80) NOT NULL,
    evidence VARCHAR(256) NOT NULL,
    reviewed_at BIGINT NOT NULL,
    PRIMARY KEY (operation_id, line_no, recorded_status, recorded_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE TABLE yiyundomain_addon_player_data (
    namespace VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    player_id BINARY(16) NOT NULL,
    revision BIGINT NOT NULL CHECK (revision > 0),
    schema_version INTEGER NOT NULL CHECK (schema_version > 0),
    data_value TEXT CHARACTER SET utf8mb4 NULL,
    PRIMARY KEY (namespace, player_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_bin;

CREATE VIEW yiyundomain_v_domains AS
SELECT d.id, d.name, p.last_name AS owner_name, d.owner, d.server_id, d.world_id, w.name AS world_name,
       CASE d.state WHEN 0 THEN 'ACTIVE' WHEN 1 THEN 'FROZEN' ELSE 'ARCHIVED' END AS state,
       d.footprint_area AS area, d.is_flat, d.version
FROM yiyundomain_domain d LEFT JOIN yiyundomain_player p ON p.id = d.owner
LEFT JOIN yiyundomain_world w ON w.server_id = d.server_id AND w.world_id = d.world_id;

CREATE VIEW yiyundomain_v_members AS
SELECT d.name AS domain_name, m.player_id, p.last_name, m.role_id, m.manager, m.expires_at
FROM yiyundomain_member m JOIN yiyundomain_domain d ON d.id = m.domain_id
LEFT JOIN yiyundomain_player p ON p.id = m.player_id;

CREATE VIEW yiyundomain_v_permissions AS
SELECT d.name AS domain_name, CASE r.subject_type WHEN 0 THEN 'ENVIRONMENT' ELSE 'GUEST' END AS subject_type,
       NULL AS player_id, f.flag_key, r.value
FROM yiyundomain_domain_rule r JOIN yiyundomain_domain d ON d.id = r.domain_id JOIN yiyundomain_flag f ON f.id = r.flag_id
UNION ALL
SELECT d.name, 'MEMBER', r.player_id, f.flag_key, r.value
FROM yiyundomain_member_rule r JOIN yiyundomain_domain d ON d.id = r.domain_id JOIN yiyundomain_flag f ON f.id = r.flag_id;

CREATE VIEW yiyundomain_v_history AS
SELECT h.id, h.domain_id, h.operation_id, h.version, h.created_at, h.topics, h.reversible,
       o.actor_id, o.actor_name, o.action, o.origin_server, o.execution_server, o.mode, o.plugin_name
FROM yiyundomain_history h JOIN yiyundomain_operation o ON o.id = h.operation_id;

CREATE VIEW yiyundomain_v_transactions AS
SELECT p.*, o.actor_name, o.action, o.origin_server FROM yiyundomain_payment p
LEFT JOIN yiyundomain_operation o ON o.id = p.operation_id;

CREATE VIEW yiyundomain_v_rentals AS
SELECT d.name AS domain_name, r.domain_id, r.price_minor, r.period_seconds, l.tenant_id, l.expires_at, l.auto_renew,
       l.contract_id, l.invoice_no, l.grace_until, l.move_out_until, m.listing_id, m.listed_at, m.deadline, m.target_id
FROM yiyundomain_rental r JOIN yiyundomain_domain d ON d.id = r.domain_id
JOIN yiyundomain_market_listing m ON m.domain_id = r.domain_id
LEFT JOIN yiyundomain_lease l ON l.domain_id = r.domain_id;

CREATE VIEW yiyundomain_v_lease_invoices AS
SELECT c.domain_name, c.tenant_id, i.contract_id, i.invoice_no, i.payee_id, i.created_at, i.period_start, i.period_end,
       i.amount_minor, i.operation_id, p.status AS payment_status, c.ended_at, c.end_reason
FROM yiyundomain_lease_invoice i JOIN yiyundomain_lease_contract c ON c.id = i.contract_id
LEFT JOIN yiyundomain_payment p ON p.operation_id = i.operation_id AND p.kind = 'rent' AND p.line_no = 0;
