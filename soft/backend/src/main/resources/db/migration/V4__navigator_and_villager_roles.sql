alter table settlement_membership drop constraint settlement_membership_role_check;
alter table settlement_membership add constraint settlement_membership_role_check
    check (member_role in ('JARL', 'NAVIGATOR', 'SHIPBUILDER', 'PRIEST', 'WARRIOR', 'VILLAGER'));

alter table audit_event drop constraint audit_event_actor_role_check;
alter table audit_event add constraint audit_event_actor_role_check
    check (actor_role in ('JARL', 'NAVIGATOR', 'SHIPBUILDER', 'PRIEST', 'WARRIOR', 'VILLAGER', 'SYSTEM'));

insert into app_user(display_name, username, password_salt, password_hash) values
    (
        'Лейф Эрикссон', 'leif',
        decode('8495a6b7c8d9eafb0c1d2e3f40516273', 'hex'),
        decode('f8575c92658d069a7982878f563ff700420e59f7b24e3a9fa9ce32c6dc858a40', 'hex')
    ),
    (
        'Гудрун', 'gudrun',
        decode('95a6b7c8d9eafb0c1d2e3f4051627384', 'hex'),
        decode('b85622490c716792cf0f6b351967cc13efff6b7b76184f2bdbbeb7a9bec35dbc', 'hex')
    )
on conflict (lower(username)) do nothing;

insert into settlement_membership(settlement_id, user_id, member_role)
select 1, u.id, demo.role
  from (values ('leif', 'NAVIGATOR'), ('gudrun', 'VILLAGER')) as demo(username, role)
  join app_user u on lower(u.username) = demo.username
 where exists (select 1 from settlement where id = 1)
   and not exists (select 1 from settlement_membership sm where sm.user_id = u.id);
