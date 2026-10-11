CREATE TABLE sys_user (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  username VARCHAR(64) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(16) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  credential_version BIGINT NOT NULL DEFAULT 0,
  must_change_password BOOLEAN NOT NULL DEFAULT TRUE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  CONSTRAINT ck_user_role CHECK (role IN ('ADMIN','TEACHER','STUDENT'))
) ENGINE=InnoDB;

CREATE TABLE major (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(32) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB;

CREATE TABLE school_class (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(32) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL, major_id BIGINT NOT NULL, entry_year SMALLINT NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  FOREIGN KEY (major_id) REFERENCES major(id),
  CONSTRAINT ck_class_year CHECK (entry_year BETWEEN 2000 AND 2200)
) ENGINE=InnoDB;

CREATE TABLE student (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL UNIQUE,
  student_no VARCHAR(32) NOT NULL UNIQUE, name VARCHAR(80) NOT NULL,
  class_id BIGINT NOT NULL, enabled BOOLEAN NOT NULL DEFAULT TRUE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  FOREIGN KEY (user_id) REFERENCES sys_user(id), FOREIGN KEY (class_id) REFERENCES school_class(id)
) ENGINE=InnoDB;

CREATE TABLE teacher (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, user_id BIGINT NOT NULL UNIQUE,
  teacher_no VARCHAR(32) NOT NULL UNIQUE, name VARCHAR(80) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  FOREIGN KEY (user_id) REFERENCES sys_user(id)
) ENGINE=InnoDB;

CREATE TABLE term (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(32) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL, start_date DATE NOT NULL, week_count SMALLINT NOT NULL,
  selection_start DATETIME(3) NOT NULL, selection_end DATETIME(3) NOT NULL,
  drop_end DATETIME(3) NOT NULL, grading_start DATETIME(3) NOT NULL,
  credit_limit DECIMAL(5,1) NOT NULL DEFAULT 30.0,
  pass_score DECIMAL(4,1) NOT NULL DEFAULT 60.0,
  status VARCHAR(16) NOT NULL DEFAULT 'PLANNED', version BIGINT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  CONSTRAINT ck_term_weeks CHECK (week_count BETWEEN 1 AND 53),
  CONSTRAINT ck_term_dates CHECK (selection_start < selection_end AND selection_end <= drop_end AND drop_end <= grading_start),
  CONSTRAINT ck_term_credit CHECK (credit_limit > 0 AND MOD(credit_limit,0.5)=0),
  CONSTRAINT ck_term_pass CHECK (pass_score BETWEEN 0 AND 100),
  CONSTRAINT ck_term_status CHECK (status IN ('PLANNED','ACTIVE','ARCHIVED'))
) ENGINE=InnoDB;

CREATE TABLE period_definition (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, term_id BIGINT NOT NULL,
  period_no SMALLINT NOT NULL, start_time TIME NOT NULL, end_time TIME NOT NULL,
  UNIQUE(term_id,period_no), FOREIGN KEY (term_id) REFERENCES term(id),
  CONSTRAINT ck_period_no CHECK (period_no BETWEEN 1 AND 24),
  CONSTRAINT ck_period_times CHECK (start_time < end_time)
) ENGINE=InnoDB;

CREATE TABLE curriculum_plan (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, major_id BIGINT NOT NULL,
  entry_year SMALLINT NOT NULL, elective_credit_target DECIMAL(5,1) NOT NULL,
  UNIQUE(major_id,entry_year), FOREIGN KEY (major_id) REFERENCES major(id),
  CONSTRAINT ck_plan_credit CHECK (elective_credit_target >= 0 AND MOD(elective_credit_target,0.5)=0)
) ENGINE=InnoDB;

CREATE TABLE course (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(32) NOT NULL UNIQUE,
  name VARCHAR(100) NOT NULL, description VARCHAR(2000) NOT NULL DEFAULT '',
  credits DECIMAL(4,1) NOT NULL, category VARCHAR(16) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  CONSTRAINT ck_course_credit CHECK (credits > 0 AND MOD(credits,0.5)=0),
  CONSTRAINT ck_course_category CHECK (category IN ('REQUIRED','ELECTIVE'))
) ENGINE=InnoDB;

CREATE TABLE course_prerequisite (
  course_id BIGINT NOT NULL, prerequisite_course_id BIGINT NOT NULL,
  PRIMARY KEY(course_id,prerequisite_course_id),
  FOREIGN KEY (course_id) REFERENCES course(id), FOREIGN KEY (prerequisite_course_id) REFERENCES course(id),
  CONSTRAINT ck_prerequisite_self CHECK (course_id <> prerequisite_course_id)
) ENGINE=InnoDB;

CREATE TABLE interest_tag (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(32) NOT NULL UNIQUE, name VARCHAR(80) NOT NULL UNIQUE
) ENGINE=InnoDB;
CREATE TABLE course_tag (
  course_id BIGINT NOT NULL, tag_id BIGINT NOT NULL, PRIMARY KEY(course_id,tag_id),
  FOREIGN KEY (course_id) REFERENCES course(id), FOREIGN KEY (tag_id) REFERENCES interest_tag(id)
) ENGINE=InnoDB;
CREATE TABLE student_interest (
  student_id BIGINT NOT NULL, tag_id BIGINT NOT NULL, PRIMARY KEY(student_id,tag_id),
  FOREIGN KEY (student_id) REFERENCES student(id), FOREIGN KEY (tag_id) REFERENCES interest_tag(id)
) ENGINE=InnoDB;

CREATE TABLE course_offering (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, code VARCHAR(48) NOT NULL UNIQUE,
  course_id BIGINT NOT NULL, term_id BIGINT NOT NULL, teacher_id BIGINT NOT NULL,
  capacity INT NOT NULL, credit_snapshot DECIMAL(4,1) NOT NULL, category_snapshot VARCHAR(16) NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT', version BIGINT NOT NULL DEFAULT 0,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  FOREIGN KEY (course_id) REFERENCES course(id), FOREIGN KEY (term_id) REFERENCES term(id),
  FOREIGN KEY (teacher_id) REFERENCES teacher(id),
  INDEX ix_offering_term_status(term_id,status), INDEX ix_offering_teacher_term(teacher_id,term_id),
  INDEX ix_offering_course_term(course_id,term_id),
  CONSTRAINT ck_offering_capacity CHECK (capacity > 0),
  CONSTRAINT ck_offering_credit CHECK (credit_snapshot > 0 AND MOD(credit_snapshot,0.5)=0),
  CONSTRAINT ck_offering_category CHECK (category_snapshot IN ('REQUIRED','ELECTIVE')),
  CONSTRAINT ck_offering_status CHECK (status IN ('DRAFT','PUBLISHED','CLOSED','CANCELLED'))
) ENGINE=InnoDB;

CREATE TABLE offering_major (
  offering_id BIGINT NOT NULL, major_id BIGINT NOT NULL, PRIMARY KEY(offering_id,major_id),
  FOREIGN KEY (offering_id) REFERENCES course_offering(id), FOREIGN KEY (major_id) REFERENCES major(id)
) ENGINE=InnoDB;
CREATE TABLE offering_entry_year (
  offering_id BIGINT NOT NULL, entry_year SMALLINT NOT NULL, PRIMARY KEY(offering_id,entry_year),
  FOREIGN KEY (offering_id) REFERENCES course_offering(id),
  CONSTRAINT ck_offering_year CHECK (entry_year BETWEEN 2000 AND 2200)
) ENGINE=InnoDB;
CREATE TABLE offering_prerequisite (
  offering_id BIGINT NOT NULL, prerequisite_course_id BIGINT NOT NULL, PRIMARY KEY(offering_id,prerequisite_course_id),
  FOREIGN KEY (offering_id) REFERENCES course_offering(id), FOREIGN KEY (prerequisite_course_id) REFERENCES course(id)
) ENGINE=InnoDB;
CREATE TABLE offering_slot (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, offering_id BIGINT NOT NULL,
  weekday SMALLINT NOT NULL, start_period SMALLINT NOT NULL, end_period SMALLINT NOT NULL,
  classroom VARCHAR(100) NOT NULL,
  FOREIGN KEY (offering_id) REFERENCES course_offering(id),
  CONSTRAINT ck_slot_day CHECK (weekday BETWEEN 1 AND 7),
  CONSTRAINT ck_slot_period CHECK (start_period >= 1 AND end_period >= start_period AND end_period <= 24)
) ENGINE=InnoDB;
CREATE TABLE offering_slot_week (
  slot_id BIGINT NOT NULL, week_no SMALLINT NOT NULL, PRIMARY KEY(slot_id,week_no),
  FOREIGN KEY (slot_id) REFERENCES offering_slot(id), CONSTRAINT ck_slot_week CHECK (week_no BETWEEN 1 AND 53)
) ENGINE=InnoDB;

CREATE TABLE enrollment (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, student_id BIGINT NOT NULL, offering_id BIGINT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'ENROLLED',
  enrolled_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3), dropped_at DATETIME(3) NULL,
  version BIGINT NOT NULL DEFAULT 0,
  UNIQUE(student_id,offering_id), INDEX ix_enrollment_offering_status(offering_id,status),
  INDEX ix_enrollment_student_status(student_id,status),
  FOREIGN KEY (student_id) REFERENCES student(id), FOREIGN KEY (offering_id) REFERENCES course_offering(id),
  CONSTRAINT ck_enrollment_status CHECK (status IN ('ENROLLED','DROPPED','CANCELLED'))
) ENGINE=InnoDB;

CREATE TABLE grade (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, enrollment_id BIGINT NOT NULL UNIQUE,
  score DECIMAL(4,1) NULL, published_at DATETIME(3) NULL,
  version BIGINT NOT NULL DEFAULT 0, updated_by BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  FOREIGN KEY (enrollment_id) REFERENCES enrollment(id), FOREIGN KEY (updated_by) REFERENCES sys_user(id),
  CONSTRAINT ck_grade_score CHECK (score IS NULL OR score BETWEEN 0 AND 100),
  CONSTRAINT ck_grade_publish CHECK (published_at IS NULL OR score IS NOT NULL)
) ENGINE=InnoDB;
CREATE TABLE grade_change (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, grade_id BIGINT NOT NULL,
  before_score DECIMAL(4,1) NULL, after_score DECIMAL(4,1) NOT NULL,
  reason VARCHAR(500) NOT NULL, actor_id BIGINT NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  FOREIGN KEY (grade_id) REFERENCES grade(id), FOREIGN KEY (actor_id) REFERENCES sys_user(id),
  CONSTRAINT ck_grade_change_score CHECK (after_score BETWEEN 0 AND 100),
  CONSTRAINT ck_grade_reason CHECK (CHAR_LENGTH(TRIM(reason)) > 0)
) ENGINE=InnoDB;
CREATE TABLE notification (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, recipient_id BIGINT NOT NULL,
  event_type VARCHAR(64) NOT NULL, entity_type VARCHAR(32) NOT NULL, entity_id BIGINT NOT NULL,
  title VARCHAR(150) NOT NULL, body VARCHAR(2000) NOT NULL, read_at DATETIME(3) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  FOREIGN KEY (recipient_id) REFERENCES sys_user(id), INDEX ix_notice_recipient(recipient_id,read_at,created_at)
) ENGINE=InnoDB;
CREATE TABLE audit_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, actor_id BIGINT NOT NULL,
  event_type VARCHAR(64) NOT NULL, entity_type VARCHAR(32) NOT NULL, entity_id BIGINT NOT NULL,
  before_data JSON NULL, after_data JSON NULL, reason VARCHAR(500) NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  FOREIGN KEY (actor_id) REFERENCES sys_user(id),
  INDEX ix_audit_entity(entity_type,entity_id,created_at), INDEX ix_audit_actor(actor_id,created_at)
) ENGINE=InnoDB;
