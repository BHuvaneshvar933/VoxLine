ALTER TABLE processing_jobs
    ADD COLUMN render_mode VARCHAR(16) NOT NULL DEFAULT 'NONE';

CREATE TABLE rendered_videos (
    id UUID PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES processing_jobs(id) ON DELETE CASCADE,
    render_mode VARCHAR(16) NOT NULL,
    storage_key VARCHAR(512) NOT NULL,
    size BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_rendered_videos_job_mode UNIQUE (job_id, render_mode)
);

CREATE INDEX idx_rendered_videos_job_id ON rendered_videos (job_id);
