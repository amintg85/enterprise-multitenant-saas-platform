alter table organizations add column billing_revision bigint not null default 0;
create table stripe_object_versions (
    object_id varchar(255) primary key,
    event_created bigint not null
);
