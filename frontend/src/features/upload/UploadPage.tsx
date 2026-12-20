import { useRef, useState, type DragEvent, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useQueryClient } from '@tanstack/react-query';
import { CheckCircle2, FileVideo, Languages, UploadCloud, X } from 'lucide-react';
import axios from 'axios';
import { AppShell } from '@/components/AppShell';
import { Card } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { formatBytes } from '@/components/StatusBadge';
import { videosApi } from '@/api/videos';
import { jobsApi } from '@/api/jobs';
import { LANGUAGE_OPTIONS, type RenderMode } from '@/types/jobs';
import type { ApiErrorPayload } from '@/types/auth';

const ALLOWED_EXTENSIONS = new Set(['mp4', 'mov', 'mkv']);

export function UploadPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const fileInputRef = useRef<HTMLInputElement>(null);

  const [selectedFile, setSelectedFile] = useState<File | null>(null);
  const [dragActive, setDragActive] = useState(false);
  const [sourceLanguage, setSourceLanguage] = useState(
    () => localStorage.getItem('voxbridge_default_source_lang') ?? 'en'
  );
  const [targetLanguage, setTargetLanguage] = useState(
    () => localStorage.getItem('voxbridge_default_target_lang') ?? 'hi'
  );
  const [renderMode, setRenderMode] = useState<RenderMode>('NONE');
  const [uploadProgress, setUploadProgress] = useState<number>(0);
  const [phase, setPhase] = useState<'idle' | 'uploading' | 'creating_job'>('idle');
  const [error, setError] = useState<string | null>(null);

  const validateAndSelectFile = (file: File) => {
    setError(null);
    const ext = file.name.split('.').pop()?.toLowerCase() ?? '';
    if (!ALLOWED_EXTENSIONS.has(ext)) {
      setError('Unsupported file format. Please choose an MP4, MOV, or MKV video.');
      return;
    }
    if (file.size === 0) {
      setError('Selected file is empty.');
      return;
    }
    setSelectedFile(file);
  };

  const handleDrop = (e: DragEvent<HTMLDivElement>) => {
    e.preventDefault();
    setDragActive(false);
    const file = e.dataTransfer.files?.[0];
    if (file) {
      validateAndSelectFile(file);
    }
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!selectedFile) {
      setError('Please select a video file first.');
      return;
    }
    if (sourceLanguage === targetLanguage) {
      setError('Source and target languages must be different.');
      return;
    }

    setError(null);
    setUploadProgress(0);

    try {
      setPhase('uploading');
      const video = await videosApi.upload(selectedFile, (pct) => setUploadProgress(pct));

      setPhase('creating_job');
      const job = await jobsApi.create({
        videoId: video.id,
        sourceLanguage,
        targetLanguage,
        renderMode,
      });

      await queryClient.invalidateQueries({ queryKey: ['jobs'] });
      navigate(`/jobs/${job.id}`);
    } catch (err) {
      if (axios.isAxiosError<ApiErrorPayload>(err)) {
        setError(err.response?.data?.message ?? 'Upload or job creation failed');
      } else {
        setError('Upload or job creation failed');
      }
      setPhase('idle');
    }
  };

  const busy = phase !== 'idle';

  return (
    <AppShell>
      <div className="mx-auto max-w-3xl space-y-6">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">New Video Translation</h1>
          <p className="mt-1 text-sm text-slate-400">
            Upload a video to MinIO/S3 object storage and configure your translation job.
          </p>
        </div>

        <form onSubmit={handleSubmit} className="space-y-6">
          <Card>
            <h2 className="mb-4 flex items-center gap-2 text-sm font-semibold text-slate-200">
              <UploadCloud className="h-4 w-4 text-primary" />
              1. Select Video File
            </h2>

            <div
              onDragOver={(e) => {
                e.preventDefault();
                setDragActive(true);
              }}
              onDragLeave={() => setDragActive(false)}
              onDrop={handleDrop}
              onClick={() => !busy && fileInputRef.current?.click()}
              className={`cursor-pointer rounded-xl border-2 border-dashed p-8 text-center transition-colors ${
                dragActive
                  ? 'border-primary bg-primary/10'
                  : 'border-border bg-slate-950/40 hover:border-slate-600'
              }`}
            >
              <input
                ref={fileInputRef}
                type="file"
                accept=".mp4,.mov,.mkv,video/mp4,video/quicktime,video/x-matroska"
                className="hidden"
                aria-label="Video file input"
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  if (file) validateAndSelectFile(file);
                }}
              />

              {selectedFile ? (
                <div className="flex items-center justify-between gap-4 text-left">
                  <div className="flex items-center gap-3">
                    <div className="flex h-11 w-11 items-center justify-center rounded-lg bg-primary/15 text-primary">
                      <FileVideo className="h-5 w-5" />
                    </div>
                    <div>
                      <p className="text-sm font-medium text-foreground">{selectedFile.name}</p>
                      <p className="text-xs text-slate-400">{formatBytes(selectedFile.size)}</p>
                    </div>
                  </div>
                  {!busy && (
                    <button
                      type="button"
                      onClick={(e) => {
                        e.stopPropagation();
                        setSelectedFile(null);
                      }}
                      className="rounded-lg p-1.5 text-slate-400 hover:bg-muted hover:text-foreground"
                      aria-label="Remove selected file"
                    >
                      <X className="h-4 w-4" />
                    </button>
                  )}
                </div>
              ) : (
                <div className="space-y-2">
                  <UploadCloud className="mx-auto h-10 w-10 text-slate-400" />
                  <p className="text-sm font-medium">Drag and drop a video here, or click to browse</p>
                  <p className="text-xs text-slate-400">Supports MP4, MOV, and MKV up to 500 MB</p>
                </div>
              )}
            </div>

            {phase !== 'idle' && (
              <div className="mt-4 space-y-2">
                <div className="flex items-center justify-between text-xs text-slate-300">
                  <span>
                    {phase === 'uploading'
                      ? 'Uploading video stream to object storage...'
                      : 'Creating processing job...'}
                  </span>
                  <span>{uploadProgress}%</span>
                </div>
                <div className="h-2 overflow-hidden rounded-full bg-muted">
                  <div
                    className="h-full bg-primary transition-all duration-200"
                    style={{ width: `${uploadProgress}%` }}
                  />
                </div>
              </div>
            )}
          </Card>

          <Card>
            <h2 className="mb-4 flex items-center gap-2 text-sm font-semibold text-slate-200">
              <Languages className="h-4 w-4 text-primary" />
              2. Language Configuration
            </h2>

            <div className="grid gap-4 sm:grid-cols-2">
              <div className="space-y-1.5">
                <label htmlFor="sourceLanguage" className="block text-sm font-medium text-slate-300">
                  Source Language
                </label>
                <select
                  id="sourceLanguage"
                  value={sourceLanguage}
                  disabled={busy}
                  onChange={(e) => setSourceLanguage(e.target.value)}
                  className="w-full rounded-lg border border-border bg-slate-950/70 px-3.5 py-2.5 text-sm text-foreground focus:border-primary focus:outline-none focus:ring-1 focus:ring-primary"
                >
                  <option value="auto">Auto-detect (Whisper)</option>
                  {LANGUAGE_OPTIONS.map((lang) => (
                    <option key={lang.code} value={lang.code}>
                      {lang.label}
                    </option>
                  ))}
                </select>
              </div>

              <div className="space-y-1.5">
                <label htmlFor="targetLanguage" className="block text-sm font-medium text-slate-300">
                  Target Subtitle Language
                </label>
                <select
                  id="targetLanguage"
                  value={targetLanguage}
                  disabled={busy}
                  onChange={(e) => setTargetLanguage(e.target.value)}
                  className="w-full rounded-lg border border-border bg-slate-950/70 px-3.5 py-2.5 text-sm text-foreground focus:border-primary focus:outline-none focus:ring-1 focus:ring-primary"
                >
                  {LANGUAGE_OPTIONS.map((lang) => (
                    <option key={lang.code} value={lang.code}>
                      {lang.label}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div className="mt-4 space-y-1.5">
              <label htmlFor="renderMode" className="block text-sm font-medium text-slate-300">
                Video Export Option
              </label>
              <select
                id="renderMode"
                value={renderMode}
                disabled={busy}
                onChange={(e) => setRenderMode(e.target.value as RenderMode)}
                className="w-full rounded-lg border border-border bg-slate-950/70 px-3.5 py-2.5 text-sm text-foreground focus:border-primary focus:outline-none focus:ring-1 focus:ring-primary"
              >
                <option value="NONE">Subtitles only (.SRT &amp; .VTT — fastest)</option>
                <option value="SOFT">Render MP4 with switchable soft subtitles</option>
                <option value="HARD">Render MP4 with permanently burned-in subtitles</option>
              </select>
            </div>
          </Card>

          {error && (
            <div className="rounded-lg border border-red-500/40 bg-red-500/10 px-4 py-3 text-sm text-red-300">
              {error}
            </div>
          )}

          <div className="flex items-center justify-end gap-3">
            <Button type="button" variant="secondary" disabled={busy} onClick={() => navigate('/dashboard')}>
              Cancel
            </Button>
            <Button type="submit" disabled={busy || !selectedFile} className="gap-2">
              <CheckCircle2 className="h-4 w-4" />
              {busy ? 'Processing...' : 'Upload & Create Job'}
            </Button>
          </div>
        </form>
      </div>
    </AppShell>
  );
}
