-- Existing rows get NULL. Separate instant column addition from the in-place FK
-- operation to avoid a table-copy/rename on Windows installations with Unicode paths.
ALTER TABLE school_class ADD COLUMN mentor_teacher_id BIGINT NULL, ALGORITHM=INSTANT;
SET @leave_previous_fk_checks = @@SESSION.foreign_key_checks;
SET SESSION foreign_key_checks = 0;
ALTER TABLE school_class ADD CONSTRAINT fk_class_mentor FOREIGN KEY (mentor_teacher_id) REFERENCES teacher(id), ALGORITHM=INPLACE;
SET SESSION foreign_key_checks = @leave_previous_fk_checks;

CREATE TABLE leave_request (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    student_id BIGINT NOT NULL,
    class_id BIGINT NOT NULL,
    kind VARCHAR(16) NOT NULL,
    offering_id BIGINT NULL,
    reviewer_id BIGINT NOT NULL,
    leave_type VARCHAR(16) NOT NULL,
    starts_at DATETIME(3) NOT NULL,
    ends_at DATETIME(3) NOT NULL,
    reason VARCHAR(1000) NOT NULL,
    destination VARCHAR(200) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    reviewed_by BIGINT NULL,
    reviewed_at DATETIME(3) NULL,
    review_note VARCHAR(500) NULL,
    withdrawn_at DATETIME(3) NULL,
    version BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    FOREIGN KEY(student_id) REFERENCES student(id),
    FOREIGN KEY(class_id) REFERENCES school_class(id),
    FOREIGN KEY(offering_id) REFERENCES course_offering(id),
    FOREIGN KEY(reviewer_id) REFERENCES teacher(id),
    FOREIGN KEY(reviewed_by) REFERENCES sys_user(id),
    CONSTRAINT ck_leave_kind CHECK ((kind='COURSE' AND offering_id IS NOT NULL AND destination IS NULL) OR (kind='CAMPUS' AND offering_id IS NULL AND destination IS NOT NULL)),
    CONSTRAINT ck_leave_dates CHECK (starts_at < ends_at),
    CONSTRAINT ck_leave_type CHECK (leave_type IN ('PERSONAL','SICK','OTHER')),
    CONSTRAINT ck_leave_status CHECK (status IN ('PENDING','APPROVED','REJECTED','WITHDRAWN')),
    INDEX ix_leave_student_dates(student_id,starts_at,ends_at),
    INDEX ix_leave_reviewer_status(reviewer_id,status),
    INDEX ix_leave_status(status)
) ENGINE=InnoDB;

CREATE TABLE leave_action (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    leave_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    action VARCHAR(16) NOT NULL,
    note VARCHAR(500) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    FOREIGN KEY(leave_id) REFERENCES leave_request(id),
    FOREIGN KEY(actor_id) REFERENCES sys_user(id),
    CONSTRAINT ck_leave_action CHECK (action IN ('SUBMITTED','APPROVED','REJECTED','WITHDRAWN')),
    INDEX ix_leave_action_request(leave_id,id)
) ENGINE=InnoDB;
