-- Composite indexes supporting public job search filters and sorting (Task 6 / Task 7).
CREATE INDEX idx_jobs_status_posted_date
    ON jobs (status, posted_date);

CREATE INDEX idx_jobs_status_category_experience
    ON jobs (status, category, experience_level);

CREATE INDEX idx_jobs_status_work_type_remote
    ON jobs (status, work_type, remote);

CREATE INDEX idx_jobs_status_salary
    ON jobs (status, salary_min, salary_max);
