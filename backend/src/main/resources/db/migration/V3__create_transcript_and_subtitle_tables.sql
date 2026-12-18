ALTER TABLE processing_jobs
    ADD COLUMN glossary_json TEXT;

CREATE TABLE transcript_segments (
    id UUID PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES processing_jobs(id) ON DELETE CASCADE,
    segment_index INTEGER NOT NULL,
    start_time DOUBLE PRECISION NOT NULL,
    end_time DOUBLE PRECISION NOT NULL,
    original_text TEXT NOT NULL,
    CONSTRAINT uk_transcript_job_index UNIQUE (job_id, segment_index)
);

CREATE INDEX idx_transcript_segments_job_index ON transcript_segments (job_id, segment_index);

CREATE TABLE translated_segments (
    id UUID PRIMARY KEY,
    transcript_segment_id UUID NOT NULL REFERENCES transcript_segments(id) ON DELETE CASCADE,
    translated_text TEXT NOT NULL,
    needs_review BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uk_translated_transcript_segment UNIQUE (transcript_segment_id)
);

CREATE TABLE subtitle_files (
    id UUID PRIMARY KEY,
    job_id UUID NOT NULL REFERENCES processing_jobs(id) ON DELETE CASCADE,
    format VARCHAR(16) NOT NULL,
    storage_key VARCHAR(512) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_subtitle_files_job_format UNIQUE (job_id, format)
);

CREATE INDEX idx_subtitle_files_job_id ON subtitle_files (job_id);
