SELECT dom.id, dom.name, player.last_name AS owner_name, dom.owner, dom.server_id, dom.world_id, world.name AS world_name,
       CASE dom.state WHEN 0 THEN 'ACTIVE' WHEN 1 THEN 'FROZEN' ELSE 'ARCHIVED' END AS state,
       dom.footprint_area AS area, dom.spent_minor, dom.is_flat, dom.version
FROM yiyundomain_domain dom
LEFT JOIN yiyundomain_player player ON player.id = dom.owner
LEFT JOIN yiyundomain_world world ON world.server_id = dom.server_id AND world.world_id = dom.world_id
ORDER BY dom.footprint_area DESC, dom.id LIMIT 100;

SELECT dom.name AS domain_name, membership.player_id, player.last_name, membership.role_id, membership.manager, membership.expires_at
FROM yiyundomain_member membership
JOIN yiyundomain_domain dom ON dom.id = membership.domain_id
LEFT JOIN yiyundomain_player player ON player.id = membership.player_id
ORDER BY dom.name, membership.player_id LIMIT 100;

SELECT dom.name AS domain_name, CASE rules.subject_type WHEN 0 THEN 'ENVIRONMENT' ELSE 'GUEST' END AS subject_type,
       NULL AS player_id, flag.flag_key, rules.value
FROM yiyundomain_domain_rule rules
JOIN yiyundomain_domain dom ON dom.id = rules.domain_id
JOIN yiyundomain_flag flag ON flag.id = rules.flag_id
UNION ALL
SELECT dom.name, 'MEMBER', rules.player_id, flag.flag_key, rules.value
FROM yiyundomain_member_rule rules
JOIN yiyundomain_domain dom ON dom.id = rules.domain_id
JOIN yiyundomain_flag flag ON flag.id = rules.flag_id
ORDER BY domain_name, subject_type, flag_key, player_id LIMIT 100;

SELECT hist.id, hist.domain_id, hist.operation_id, hist.version, hist.created_at, hist.topics, hist.reversible,
       op.actor_id, op.actor_name, op.action, op.origin_server, op.execution_server, op.mode, op.plugin_name
FROM yiyundomain_history hist
JOIN yiyundomain_operation op ON op.id = hist.operation_id
ORDER BY hist.created_at DESC, hist.version DESC, hist.id DESC LIMIT 100;

SELECT payment.*, op.actor_name, op.action, op.origin_server
FROM yiyundomain_payment payment
LEFT JOIN yiyundomain_operation op ON op.id = payment.operation_id
ORDER BY payment.created_at DESC, payment.operation_id, payment.line_no LIMIT 100;

SELECT dom.name AS domain_name, terms.domain_id, listing.price_minor, terms.period_seconds, lease.tenant_id,
       lease.expires_at, lease.auto_renew, lease.contract_id, lease.invoice_no, lease.grace_until, lease.move_out_until,
       listing.listing_id, listing.listed_at, listing.deadline, listing.target_id
FROM yiyundomain_rental terms
JOIN yiyundomain_domain dom ON dom.id = terms.domain_id
JOIN yiyundomain_market_listing listing ON listing.domain_id = terms.domain_id
LEFT JOIN yiyundomain_lease lease ON lease.domain_id = terms.domain_id
ORDER BY listing.listed_at DESC, terms.domain_id LIMIT 100;

SELECT lease_contract.domain_name, lease_contract.tenant_id, invoice.contract_id, invoice.invoice_no, invoice.payee_id,
       invoice.created_at, invoice.period_start, invoice.period_end, invoice.amount_minor, invoice.operation_id,
       payment.status AS payment_status, lease_contract.ended_at, lease_contract.end_reason
FROM yiyundomain_lease_invoice invoice
JOIN yiyundomain_lease_contract lease_contract ON lease_contract.id = invoice.contract_id
LEFT JOIN yiyundomain_payment payment ON payment.operation_id = invoice.operation_id
    AND payment.kind = 'rent' AND payment.line_no = 0
ORDER BY invoice.created_at DESC, invoice.contract_id DESC, invoice.invoice_no DESC LIMIT 100;
