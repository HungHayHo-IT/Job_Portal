-- Tạo 3 tài khoản demo khớp với Login.jsx (mật khẩu chung: EazyBytes@1803) bằng subquery theo tên để tránh hardcode ID.
INSERT INTO users (name, email, password_hash, mobile_number, role_id, company_id, created_at, created_by)
VALUES (
    'John Doe',
    'john@gmail.com',
    '$2a$10$j9NXiLIy2Twjn7igKUs60OZXppdNAXRj1spSOv.ax8D08W5ZusWu6',
    '0901000001',
    (SELECT id FROM roles WHERE name = 'ROLE_JOB_SEEKER'),
    NULL,
    CURRENT_TIMESTAMP,
    'SYSTEM'
);

INSERT INTO users (name, email, password_hash, mobile_number, role_id, company_id, created_at, created_by)
VALUES (
    'Sanjana Employer',
    'sanjana@gmail.com',
    '$2a$10$j9NXiLIy2Twjn7igKUs60OZXppdNAXRj1spSOv.ax8D08W5ZusWu6',
    '0901000002',
    (SELECT id FROM roles WHERE name = 'ROLE_EMPLOYER'),
    (SELECT id FROM companies WHERE name = 'TechCorp Inc.'),
    CURRENT_TIMESTAMP,
    'SYSTEM'
);

INSERT INTO users (name, email, password_hash, mobile_number, role_id, company_id, created_at, created_by)
VALUES (
    'System Admin',
    'admin@gmail.com',
    '$2a$10$j9NXiLIy2Twjn7igKUs60OZXppdNAXRj1spSOv.ax8D08W5ZusWu6',
    '0901000003',
    (SELECT id FROM roles WHERE name = 'ROLE_ADMIN'),
    NULL,
    CURRENT_TIMESTAMP,
    'SYSTEM'
);

-- Seed 6 đơn ứng tuyển mẫu của john@gmail.com (4 đơn TechCorp Inc., 1 Google, 1 Microsoft) theo đúng enum JobApplicationStatus.
INSERT INTO job_applications (user_id, job_id, applied_at, status, cover_letter, notes, created_at, created_by, updated_at, updated_by)
SELECT
    u.id,
    j.id,
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 1 DAY),
    'PENDING',
    'I am excited to apply for this opportunity at TechCorp Inc. and contribute to the team.',
    NULL,
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 1 DAY),
    'john@gmail.com',
    NULL,
    NULL
FROM users u
JOIN (
    SELECT j2.id
    FROM jobs j2
    JOIN companies c ON c.id = j2.company_id
    WHERE c.name = 'TechCorp Inc.'
    ORDER BY j2.id
    LIMIT 1 OFFSET 0
) j
WHERE u.email = 'john@gmail.com';

INSERT INTO job_applications (user_id, job_id, applied_at, status, cover_letter, notes, created_at, created_by, updated_at, updated_by)
SELECT
    u.id,
    j.id,
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 3 DAY),
    'IN_REVIEW',
    'My background aligns well with the responsibilities outlined for this TechCorp Inc. position.',
    'Strong analytical profile, moving to technical screening.',
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 3 DAY),
    'john@gmail.com',
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 2 DAY),
    'sanjana@gmail.com'
FROM users u
JOIN (
    SELECT j2.id
    FROM jobs j2
    JOIN companies c ON c.id = j2.company_id
    WHERE c.name = 'TechCorp Inc.'
    ORDER BY j2.id
    LIMIT 1 OFFSET 1
) j
WHERE u.email = 'john@gmail.com';

INSERT INTO job_applications (user_id, job_id, applied_at, status, cover_letter, notes, created_at, created_by, updated_at, updated_by)
SELECT
    u.id,
    j.id,
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 5 DAY),
    'INTERVIEW',
    'I would love to discuss how my experience can support TechCorp Inc. goals.',
    'Scheduled panel interview for next week.',
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 5 DAY),
    'john@gmail.com',
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 2 DAY),
    'sanjana@gmail.com'
FROM users u
JOIN (
    SELECT j2.id
    FROM jobs j2
    JOIN companies c ON c.id = j2.company_id
    WHERE c.name = 'TechCorp Inc.'
    ORDER BY j2.id
    LIMIT 1 OFFSET 2
) j
WHERE u.email = 'john@gmail.com';

INSERT INTO job_applications (user_id, job_id, applied_at, status, cover_letter, notes, created_at, created_by, updated_at, updated_by)
SELECT
    u.id,
    j.id,
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 2 DAY),
    'PENDING',
    'Submitting my application for consideration on the TechCorp Inc. team.',
    NULL,
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 2 DAY),
    'john@gmail.com',
    NULL,
    NULL
FROM users u
JOIN (
    SELECT j2.id
    FROM jobs j2
    JOIN companies c ON c.id = j2.company_id
    WHERE c.name = 'TechCorp Inc.'
    ORDER BY j2.id
    LIMIT 1 OFFSET 3
) j
WHERE u.email = 'john@gmail.com';

INSERT INTO job_applications (user_id, job_id, applied_at, status, cover_letter, notes, created_at, created_by, updated_at, updated_by)
SELECT
    u.id,
    j.id,
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 10 DAY),
    'HIRED',
    'Looking forward to bringing my engineering skills to Google.',
    'Offer accepted after final interview.',
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 10 DAY),
    'john@gmail.com',
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 1 DAY),
    'SYSTEM'
FROM users u
JOIN (
    SELECT j2.id
    FROM jobs j2
    JOIN companies c ON c.id = j2.company_id
    WHERE c.name = 'Google'
    ORDER BY j2.id
    LIMIT 1 OFFSET 0
) j
WHERE u.email = 'john@gmail.com';

INSERT INTO job_applications (user_id, job_id, applied_at, status, cover_letter, notes, created_at, created_by, updated_at, updated_by)
SELECT
    u.id,
    j.id,
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 12 DAY),
    'REJECTED',
    'Interested in joining Microsoft to work on large-scale systems.',
    'Position filled by an internal candidate.',
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 12 DAY),
    'john@gmail.com',
    DATE_SUB(CURRENT_TIMESTAMP, INTERVAL 4 DAY),
    'SYSTEM'
FROM users u
JOIN (
    SELECT j2.id
    FROM jobs j2
    JOIN companies c ON c.id = j2.company_id
    WHERE c.name = 'Microsoft'
    ORDER BY j2.id
    LIMIT 1 OFFSET 0
) j
WHERE u.email = 'john@gmail.com';

UPDATE jobs j
JOIN job_applications ja ON ja.job_id = j.id
SET j.applications_count = COALESCE(j.applications_count, 0) + 1
WHERE j.id > 0;
