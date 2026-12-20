export type JobStatus = 'UPLOADED' | 'QUEUED' | 'PROCESSING' | 'COMPLETED' | 'FAILED' | 'CANCELLED';

export type StageName =
  | 'AUDIO_EXTRACTION'
  | 'TRANSCRIPTION'
  | 'TRANSLATION'
  | 'SUBTITLE_GENERATION'
  | 'VIDEO_RENDERING';

export type StageStatus = 'PENDING' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED' | 'SKIPPED' | 'CANCELLED';

export type RenderMode = 'NONE' | 'SOFT' | 'HARD';

export interface VideoUploadResponse {
  id: string;
  originalFilename: string;
  format: string;
  size: number;
  duration: number | null;
  storageKey: string;
  createdAt: string;
}

export interface JobStageResponse {
  id: string;
  stageName: StageName;
  status: StageStatus;
  attemptCount: number;
  startedAt: string | null;
  completedAt: string | null;
  errorMessage: string | null;
}

export interface JobEventResponse {
  id: string;
  eventType: string;
  message: string;
  createdAt: string;
}

export interface JobResponse {
  id: string;
  videoId: string;
  originalFilename: string | null;
  videoFormat: string | null;
  videoSize: number;
  videoDuration: number | null;
  sourceLanguage: string;
  targetLanguage: string;
  status: JobStatus;
  progress: number;
  renderMode?: RenderMode;
  createdAt: string;
  updatedAt: string;
  stages: JobStageResponse[];
}

export interface JobProgressResponse {
  jobId: string;
  status: JobStatus;
  progress: number;
  currentStage: StageName | null;
  updatedAt: string;
  stages: JobStageResponse[];
  recentEvents: JobEventResponse[];
}

export interface CreateJobPayload {
  videoId: string;
  sourceLanguage: string;
  targetLanguage: string;
  glossary?: Record<string, string>;
  renderMode?: RenderMode;
}

export interface RenderedVideoResponse {
  id: string;
  renderMode: RenderMode;
  filename: string;
  size: number;
  createdAt: string;
}

export interface SubtitleFileResponse {
  id: string;
  format: 'SRT' | 'VTT';
  filename: string;
  createdAt: string;
}

export interface TranslatedSegmentResponse {
  transcriptSegmentId: string;
  translatedSegmentId: string | null;
  segmentIndex: number;
  startTime: number;
  endTime: number;
  originalText: string;
  translatedText: string;
  needsReview: boolean;
}

export const LANGUAGE_OPTIONS = [
  { code: 'en', label: 'English' },
  { code: 'hi', label: 'Hindi' },
  { code: 'te', label: 'Telugu' },
  { code: 'kn', label: 'Kannada' },
  { code: 'ta', label: 'Tamil' },
  { code: 'es', label: 'Spanish' },
  { code: 'fr', label: 'French' },
  { code: 'de', label: 'German' },
  { code: 'ja', label: 'Japanese' },
] as const;
