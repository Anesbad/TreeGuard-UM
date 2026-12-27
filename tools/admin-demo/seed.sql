-- Fictional incidents, device and user identities. Coordinates only seed the area filter.
delete from treeguard.admin_areas; -- Substitute deterministic fixture sectors for the live UM sectors.
insert into treeguard.profiles(uid,role,state) values
    ('demo-admin','admin','active'), ('demo-reporter','reporter','active'), ('second-reporter','reporter','active');
insert into treeguard.admin_areas(id,label,bounds) values
    ('library','Library approach',extensions.st_makeenvelope(101.651,3.120,101.658,3.129,4326)),
    ('residential','Residential route',extensions.st_makeenvelope(101.645,3.114,101.651,3.13,4326));
insert into treeguard.zones (id,category,anchor,visible_count,state,activated_at,updated_at,expires_at,first_corroborated_at,closed_at) values
    ('00000000-0000-4000-8000-000000000001','fallen_tree','SRID=4326;POINT(101.655 3.123)',2,
        'corroborated',now()-interval '38 min',now()-interval '15 min',now()+interval '72 h',now()-interval '15 min',null),
    ('00000000-0000-4000-8000-000000000002','broken_branch','SRID=4326;POINT(101.65057 3.12846)',1,
        'community_reported',now()-interval '90 min',now()-interval '90 min',now()+interval '22 h',null,null),
    ('00000000-0000-4000-8000-000000000003','leaning_tree','SRID=4326;POINT(101.655 3.125)',1,
        'resolved',now()-interval '1 day',now()-interval '22 h',now()+interval '3 h',null,now()-interval '22 h'),
    ('00000000-0000-4000-8000-000000000004','blocked_road','SRID=4326;POINT(101.649 3.115)',1,
        'expired',now()-interval '2 days',now()-interval '1 day',now()-interval '1 day',null,now()-interval '1 day');
insert into treeguard.reports values
    ('00000000-0000-4000-8000-000000000011','demo-reporter','00000000-0000-4000-8000-000000000001',
        'SRID=4326;POINT(101.655 3.123)',now()-interval '45 min',now()-interval '38 min','fallen_tree','A fallen trunk covers part of the walkway.','fixture-11.jpg',null,'visible'),
    ('00000000-0000-4000-8000-000000000012','second-reporter','00000000-0000-4000-8000-000000000001',
        'SRID=4326;POINT(101.6551 3.123)',now()-interval '20 min',now()-interval '15 min','fallen_tree','Reported from the opposite side of the walkway.','fixture-12.jpg',null,'visible'),
    ('00000000-0000-4000-8000-000000000013','demo-reporter','00000000-0000-4000-8000-000000000002',
        'SRID=4326;POINT(101.65057 3.12846)',now()-interval '95 min',now()-interval '90 min','broken_branch','The branch is beside a pedestrian crossing.',null,null,'visible'),
    ('00000000-0000-4000-8000-000000000014','demo-reporter','00000000-0000-4000-8000-000000000003',
        'SRID=4326;POINT(101.655 3.125)',now()-interval '25 h',now()-interval '1 day','leaning_tree','The path was cleared for this demo scenario.',null,null,'visible'),
    ('00000000-0000-4000-8000-000000000015','demo-reporter','00000000-0000-4000-8000-000000000004',
        'SRID=4326;POINT(101.649 3.115)',now()-interval '49 h',now()-interval '2 days','blocked_road',null,null,null,'hidden');
insert into treeguard.report_flags values
    ('00000000-0000-4000-8000-000000000021','00000000-0000-4000-8000-000000000012','demo-reporter','personal_info','open',now()-interval '5 min',null),
    ('00000000-0000-4000-8000-000000000022','00000000-0000-4000-8000-000000000011','second-reporter','unrelated','open',now()-interval '10 min',null);
insert into treeguard.alert_events values
    ('00000000-0000-4000-8000-000000000031','00000000-0000-4000-8000-000000000001','targeted','expanded',now()+interval '15 min');
insert into treeguard.devices(id,owner_uid,fcm_token) values
    ('00000000-0000-4000-8000-000000000033','second-reporter','fixture-33'),
    ('00000000-0000-4000-8000-000000000034','second-reporter','fixture-34');
insert into treeguard.alert_deliveries(id,event_id,user_uid) values ('00000000-0000-4000-8000-000000000032','00000000-0000-4000-8000-000000000031','second-reporter');
insert into treeguard.push_attempts values ('00000000-0000-4000-8000-000000000032','00000000-0000-4000-8000-000000000033','pending',null,null),
    ('00000000-0000-4000-8000-000000000032','00000000-0000-4000-8000-000000000034','sent',null,null);
