-- Nimbus subscription plans (reference data). stripe_price_id is filled per environment
-- (see README: "Stripe test mode") and may stay null in demo mode.
insert into plans (id, code, name, description, monthly_price_cents, seat_limit, customer_limit, api_call_limit, features, sort_order)
values
    ('7d0f3c1e-1a51-4c7a-9a5e-3b6a1f000001', 'STARTER', 'Starter', 'For small teams getting their revenue operations in order.',
     4900, 3, 250, 50000,
     '["Up to 3 seats", "250 customers", "50k API calls / month", "Revenue dashboard", "Email support"]', 1),
    ('7d0f3c1e-1a51-4c7a-9a5e-3b6a1f000002', 'GROWTH', 'Growth', 'For scaling companies that need analytics and automation.',
     19900, 15, 5000, 500000,
     '["Up to 15 seats", "5,000 customers", "500k API calls / month", "Advanced analytics", "Audit log", "Priority support"]', 2),
    ('7d0f3c1e-1a51-4c7a-9a5e-3b6a1f000003', 'ENTERPRISE', 'Enterprise', 'For organisations with compliance and scale requirements.',
     79900, 200, 100000, 5000000,
     '["Up to 200 seats", "100,000 customers", "5M API calls / month", "SSO-ready audit trail", "Dedicated success manager"]', 3);
