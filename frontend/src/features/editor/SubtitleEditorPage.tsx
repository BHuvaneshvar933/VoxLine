import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowLeft,
  Check,
  Download,
  Film,
  Play,
  RefreshCw,
  Save,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { Card } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { StatusBadge } from '@/components/StatusBadge';
import { jobsApi } from '@/api/jobs';
import type { TranslatedSegmentResponse } from '@/types/jobs';

const EMPTY_SEGMENTS: TranslatedSegmentResponse[] = [];
const EMPTY_SUBTITLES: { id: string; format: 'SRT' | 'VTT'; filename: string; createdAt: string }[] = [];

function formatTimestamp(seconds: number): string {
  const mins = Math.floor(seconds / 60);
  const secs = (seconds % 60).toFixed(2).padStart(5, '0');
  return `${String(mins).padStart(2, '0')}:${secs}`;
}

export function SubtitleEditorPage() {
  const { jobId } = useParams<{ jobId: string }>();
  const queryClient = useQueryClient();
  const videoRef = useRef<HTMLVideoElement>(null);

  const [videoUrl, setVideoUrl] = useState<string | null>(null);
  const [videoError, setVideoError] = useState<string | null>(null);
  const [currentTime, setCurrentTime] = useState(0);
  const [drafts, setDrafts] = useState<Record<string, string>>({});
  const [savedNotice, setSavedNotice] = useState<string | null>(null);

  const { data: job } = useQuery({
    queryKey: ['job', jobId],
    queryFn: () => jobsApi.get(jobId!),
    enabled: Boolean(jobId),
  });

  const { data: segments = EMPTY_SEGMENTS, isLoading } = useQuery({
    queryKey: ['job-translation', jobId],
    queryFn: () => jobsApi.getTranslation(jobId!),
    enabled: Boolean(jobId),
  });

  const { data: subtitles = EMPTY_SUBTITLES } = useQuery({
    queryKey: ['job-subtitles', jobId],
    queryFn: () => jobsApi.listSubtitles(jobId!),
    enabled: Boolean(jobId),
  });

  useEffect(() => {
    if (!jobId) return;
    let revokedUrl: string | null = null;
    let active = true;

    jobsApi
      .fetchVideoBlobUrl(jobId)
      .then((url) => {
        if (!active) {
          window.URL.revokeObjectURL?.(url);
          return;
        }
        revokedUrl = url;
        setVideoUrl(url);
      })
      .catch(() => {
        if (active) setVideoError('Video preview stream unavailable.');
      });

    return () => {
      active = false;
      if (revokedUrl) {
        window.URL.revokeObjectURL?.(revokedUrl);
      }
    };
  }, [jobId]);

  useEffect(() => {
    if (segments.length === 0) return;
    const initial: Record<string, string> = {};
    for (const seg of segments) {
      initial[seg.transcriptSegmentId] = seg.translatedText;
    }
    setDrafts(initial);
  }, [segments]);

  const saveSegmentMutation = useMutation({
    mutationFn: ({ segmentId, text }: { segmentId: string; text: string }) =>
      jobsApi.updateSegment(jobId!, segmentId, text),
    onSuccess: (updated) => {
      queryClient.setQueryData<TranslatedSegmentResponse[]>(['job-translation', jobId], (prev = []) =>
        prev.map((item) =>
          item.transcriptSegmentId === updated.transcriptSegmentId ? updated : item
        )
      );
      setSavedNotice(`Saved segment #${updated.segmentIndex}`);
      setTimeout(() => setSavedNotice(null), 2500);
    },
  });

  const regenerateMutation = useMutation({
    mutationFn: () => jobsApi.regenerateSubtitles(jobId!),
    onSuccess: (files) => {
      queryClient.setQueryData(['job-subtitles', jobId], files);
      queryClient.invalidateQueries({ queryKey: ['job-progress', jobId] });
      setSavedNotice('Regenerated .SRT and .VTT files');
      setTimeout(() => setSavedNotice(null), 3000);
    },
  });

  const activeSegment = useMemo(
    () =>
      segments.find((s) => currentTime >= s.startTime && currentTime <= s.endTime) ?? null,
    [segments, currentTime]
  );

  const seekTo = (timeSeconds: number) => {
    if (videoRef.current) {
      videoRef.current.currentTime = timeSeconds;
      videoRef.current.play().catch(() => {});
    }
    setCurrentTime(timeSeconds);
  };

  if (isLoading) {
    return (
      <AppShell>
        <div className="py-12 text-center text-sm text-slate-400">Loading subtitle editor...</div>
      </AppShell>
    );
  }

  return (
    <AppShell>
      <div className="space-y-6">
        <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
          <div>
            <Link
              to={`/jobs/${jobId}`}
              className="inline-flex items-center gap-1.5 text-xs font-medium text-slate-400 hover:text-foreground"
            >
              <ArrowLeft className="h-3.5 w-3.5" />
              Back to Job Details
            </Link>
            <div className="mt-1 flex items-center gap-3">
              <h1 className="text-2xl font-bold tracking-tight">Subtitle Editor</h1>
              {job && <StatusBadge status={job.status} />}
            </div>
            <p className="text-xs text-slate-400">
              {job?.originalFilename} ·{' '}
              <span className="uppercase">
                {job?.sourceLanguage} → {job?.targetLanguage}
              </span>
            </p>
          </div>

          <div className="flex flex-wrap items-center gap-2">
            {savedNotice && (
              <span className="inline-flex items-center gap-1 rounded-lg bg-emerald-500/15 px-3 py-1.5 text-xs font-medium text-emerald-300">
                <Check className="h-3.5 w-3.5" />
                {savedNotice}
              </span>
            )}
            <Button
              variant="primary"
              className="gap-2"
              disabled={regenerateMutation.isPending}
              onClick={() => regenerateMutation.mutate()}
            >
              <RefreshCw className={`h-4 w-4 ${regenerateMutation.isPending ? 'animate-spin' : ''}`} />
              {regenerateMutation.isPending ? 'Regenerating...' : 'Regenerate SRT / VTT'}
            </Button>
            {subtitles.map((file) => (
              <Button
                key={file.id}
                variant="secondary"
                className="gap-1.5"
                onClick={() =>
                  jobsApi.downloadSubtitle(
                    jobId!,
                    file.id,
                    `voxbridge-${job?.targetLanguage ?? 'sub'}.${file.format.toLowerCase()}`
                  )
                }
              >
                <Download className="h-4 w-4" />
                .{file.format}
              </Button>
            ))}
          </div>
        </div>

        <div className="grid gap-6 lg:grid-cols-12">
          <div className="space-y-4 lg:col-span-5">
            <Card className="p-4">
              <h2 className="mb-3 flex items-center gap-2 text-sm font-semibold">
                <Film className="h-4 w-4 text-primary" />
                Synchronized Video Preview
              </h2>

              <div className="relative overflow-hidden rounded-lg bg-black aspect-video flex items-center justify-center">
                {videoUrl ? (
                  <>
                    <video
                      ref={videoRef}
                      src={videoUrl}
                      controls
                      onTimeUpdate={(e) => setCurrentTime(e.currentTarget.currentTime)}
                      className="h-full w-full"
                    />
                    {activeSegment && (
                      <div className="pointer-events-none absolute bottom-12 left-4 right-4 text-center">
                        <span className="inline-block rounded bg-black/80 px-3 py-1.5 text-sm font-medium text-white shadow">
                          {drafts[activeSegment.transcriptSegmentId] ?? activeSegment.translatedText}
                        </span>
                      </div>
                    )}
                  </>
                ) : (
                  <p className="px-4 text-center text-xs text-slate-400">
                    {videoError ?? 'Loading video stream...'}
                  </p>
                )}
              </div>

              <div className="mt-3 flex items-center justify-between text-xs text-slate-400">
                <span>Current Time: {formatTimestamp(currentTime)}</span>
                <span>{segments.length} segment(s)</span>
              </div>
            </Card>
          </div>

          <div className="lg:col-span-7">
            <Card className="p-0 overflow-hidden">
              <div className="border-b border-border px-5 py-3.5">
                <h2 className="text-sm font-semibold">Editable Subtitle Segments</h2>
                <p className="text-xs text-slate-400">
                  Click any timestamp to jump the video, edit translated text, save, then regenerate SRT/VTT.
                </p>
              </div>

              <div className="max-h-[600px] divide-y divide-border overflow-y-auto">
                {segments.map((seg) => {
                  const draft = drafts[seg.transcriptSegmentId] ?? seg.translatedText;
                  const isDirty = draft.trim() !== seg.translatedText.trim();
                  const isActive = activeSegment?.transcriptSegmentId === seg.transcriptSegmentId;

                  return (
                    <div
                      key={seg.transcriptSegmentId}
                      className={`p-4 transition-colors ${
                        isActive ? 'bg-primary/10' : 'hover:bg-muted/20'
                      }`}
                    >
                      <div className="mb-2 flex items-center justify-between gap-2">
                        <button
                          type="button"
                          onClick={() => seekTo(seg.startTime)}
                          className="inline-flex items-center gap-1.5 rounded bg-muted px-2 py-1 font-mono text-xs text-slate-200 hover:bg-primary/20 hover:text-primary"
                        >
                          <Play className="h-3 w-3" />
                          #{seg.segmentIndex} · {formatTimestamp(seg.startTime)} → {formatTimestamp(seg.endTime)}
                        </button>

                        <div className="flex items-center gap-2">
                          {seg.needsReview && (
                            <span className="inline-flex items-center gap-1 rounded bg-amber-500/15 px-2 py-0.5 text-[11px] font-medium text-amber-300">
                              <AlertTriangle className="h-3 w-3" />
                              Timing review
                            </span>
                          )}
                          <Button
                            variant={isDirty ? 'primary' : 'secondary'}
                            className="gap-1.5 px-2.5 py-1 text-xs"
                            disabled={!isDirty || saveSegmentMutation.isPending}
                            onClick={() =>
                              saveSegmentMutation.mutate({
                                segmentId: seg.transcriptSegmentId,
                                text: draft,
                              })
                            }
                          >
                            <Save className="h-3.5 w-3.5" />
                            Save
                          </Button>
                        </div>
                      </div>

                      <p className="mb-2 text-xs text-slate-400">
                        <span className="font-semibold uppercase text-slate-500">Original: </span>
                        {seg.originalText}
                      </p>

                      <textarea
                        rows={2}
                        aria-label={`Translated segment ${seg.segmentIndex}`}
                        value={draft}
                        onChange={(e) =>
                          setDrafts((prev) => ({
                            ...prev,
                            [seg.transcriptSegmentId]: e.target.value,
                          }))
                        }
                        className="w-full rounded-lg border border-border bg-slate-950/70 px-3 py-2 text-sm text-foreground focus:border-primary focus:outline-none focus:ring-1 focus:ring-primary"
                      />
                    </div>
                  );
                })}
              </div>
            </Card>
          </div>
        </div>
      </div>
    </AppShell>
  );
}
