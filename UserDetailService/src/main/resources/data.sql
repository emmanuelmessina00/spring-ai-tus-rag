-- Seed Keycloak realm users into users table at application startup (non-test profiles)
-- Maps: id (UUID), full_name=username, email, organization='Keycloak', role from realm role, timestamps now()

-- john (realm role: admin -> Role.ADMIN)
INSERT INTO users (id, full_name, email, organization, role, department, storage_quota, notes, created_at, updated_at)
VALUES (
    '7380f87b-4818-4525-80ab-585e86847199',
    'john',
    'john.doe@polito.it',
    'Keycloak',
    'ADMIN',
    NULL,
    NULL,
    'Seeded from Keycloak realm export',
    NOW(),
    NOW()
)
ON CONFLICT (email) DO NOTHING;

-- bob (realm role: staff -> Role.STAFF)
INSERT INTO users (id, full_name, email, organization, role, department, storage_quota, notes, created_at, updated_at)
VALUES (
    '0f49a701-3d68-4aa5-9c74-79769f7cffc0',
    'bob',
    'bob@polito.it',
    'Keycloak',
    'STAFF',
    'secretary',
    NULL,
    'Seeded from Keycloak realm export',
    NOW(),
    NOW()
)
ON CONFLICT (email) DO NOTHING;

-- mary (realm role: staff -> Role.MANAGER)
INSERT INTO users (id, full_name, email, organization, role, department, storage_quota, notes, created_at, updated_at)
VALUES (
           'b19199ca-aa04-494b-b820-913338404fbd',
           'mary',
           'mary@polito.it',
           'Keycloak',
           'MANAGER',
           'secretary',
           NULL,
           'Seeded from Keycloak realm export',
           NOW(),
           NOW()
       )
ON CONFLICT (email) DO NOTHING;
