-- One transaction gate for the first single-school deployment. No process-local locks.
CREATE TABLE academic_write_lock (id INT PRIMARY KEY, CONSTRAINT ck_academic_lock CHECK (id=1)) ENGINE=InnoDB;
INSERT INTO academic_write_lock(id) VALUES(1);
ALTER TABLE major ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE school_class ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE student ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE teacher ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE course ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE curriculum_plan ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE interest_tag ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
