INSERT INTO knowledge.folder (id, name, path, complete_path, created_by_user_id)
VALUES ('00000000-0000-0000-0000-000000000001', '', '/', '/',
        '00000000-0000-0000-0000-000000000001');

INSERT INTO knowledge.folder (id, name, path, complete_path, parent_id, created_by_user_id)
VALUES ('00000000-0000-0000-0000-000000000002', 'Users', '/', '/Users',
        '00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001');

INSERT INTO knowledge.folder_group (folder_id, group_id)
VALUES ('00000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000001');
