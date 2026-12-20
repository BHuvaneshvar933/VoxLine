import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  AlertTriangle,
  ArrowLeft,
  Ban,
  CheckCircle2,
  Clock,
  Download,
  Edit3,
  FileText,
  Film,
  Layers,
  Radio,
  RotateCcw,
} from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { Card } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { formatBytes, StatusBadge } from '@/components/StatusBadge';
import { jobsApi } from '@/api/jobs';
import { useJobEventsStream } from '@/hooks/useJobEventsStream';
import type { RenderMode } from '@/types/jobs';

function formatTime(seconds: number): string {
  const mins = Math.floor(seconds / 60);
  const secs = (seconds % 60).toFixed(1).padStart(4, '0');
  return `${String(mins).padStart(2, '0')}:${secs}`;
}

export function JobDetailPage() {
  const { jobId } = useParams<{ jobId: string }>();
  const queryClient = useQueryClient();

  const { data: job, isLoading } = useQuery({
    queryKey: ['job', jobId],
    queryFn: () => jobsApi.get(jobId!),
    enabled: Boolean(jobId),
  });

  const isActive = job?.status === 'QUEUED' || job?.status === 'PROCESSING';
  const { connected: sseConnected } = useJobEventsStream(jobId, Boolean(isActive));

  const { data: progress } = useQuery({
    queryKey: ['job-progress', jobId],
    queryFn: () => jobsApi.getProgress(jobId!),
    enabled: Boolean(jobId),
    refetchInterval: isActive && !sseConnected ? 3000 : false,
  });

  const isCompleted = job?.status === 'COMPLETED';

  const { data: subtitles = [] } = useQuery({
    queryKey: ['job-subtitles', jobId],
    queryFn: () => jobsApi.listSubtitles(jobId!),
    enabled: Boolean(jobId) && isCompleted,
  });

  const { data: segments = [] } = useQuery({
    queryKey: ['job-translation', jobId],
    queryFn: () => jobsApi.getTranslation(jobId!),
    enabled: Boolean(jobId) && isCompleted,
  });

  const renderingInProgress = (progress?.stages ?? job?.stages ?? []).some(
    (s) => s.stageName === 'VIDEO_RENDERING' && s.status === 'IN_PROGRESS'
  );

  const { data: renderedVideos = [] } = useQuery({
    queryKey: ['job-rendered', jobId],
    queryFn: () => jobsApi.listRenderedVideos(jobId!),
    enabled: Boolean(jobId) && isCompleted,
    refetchInterval: renderingInProgress ? 2000 : false,
  });

  const renderMutation = useMutation({
    mutationFn: (mode: RenderMode) => jobsApi.startRender(jobId!, mode),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['job', jobId] });
      queryClient.invalidateQueries({ queryKey: ['job-progress', jobId] });
      queryClient.invalidateQueries({ queryKey: ['job-rendered', jobId] });
    },
  });

  const cancelMutation = useMutation({
    mutationFn: () => jobsApi.cancel(jobId!),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['job', jobId] });
      queryClient.invalidateQueries({ queryKey: ['job-progress', jobId] });
      queryClient.invalidateQueries({ queryKey: ['jobs'] });
    },
  });

  const retryMutation = useMutation({
    mutationFn: () => jobsApi.retry(jobId!),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['job', jobId] });
      queryClient.invalidateQueries({ queryKey: ['job-progress', jobId] });
      queryClient.invalidateQueries({ queryKey: ['jobs'] });
    },
  });

  if (isLoading) {
    return (
      <AppShell>
        <div className="py-12 text-center text-sm text-slate-400">Loading job details...</div>
      </AppShell>
    );
  }

  if (!job) {
    return (
      <AppShell>
        <Card className="space-y-3 text-center">
          <p className="text-sm text-red-400">Job not found or access denied.</p>
          <Link to="/dashboard">
            <Button variant="secondary">Back to Dashboard</Button>
          </Link>
        </Card>
      </AppShell>
    );
  }

  const canCancel = job.status !== 'COMPLETED' && job.status !== 'CANCELLED';
  const canRetry = job.status === 'FAILED' || job.status === 'CANCELLED';
  const stages = progress?.stages ?? job.stages;
  const currentPercent = progress?.progress ?? job.progress;

  return (
    <AppShell>
      <div className="space-y-6">
        <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
          <div className="space-y-1">
            <Link
              to="/dashboard"
              className="inline-flex items-center gap-1.5 text-xs font-medium text-slate-400 hover:text-foreground"
            >
              <ArrowLeft className="h-3.5 w-3.5" />
              Back to Dashboard
            </Link>
            <div className="flex items-center gap-3">
              <h1 className="text-2xl font-bold tracking-tight">
                {job.originalFilename ?? 'Translation Job'}
              </h1>
              <StatusBadge status={job.status} />
            </div>
            <p className="text-xs text-slate-400">
              Job ID: <span className="font-mono">{job.id}</span> ·{' '}
              <span className="uppercase">
                {job.sourceLanguage} → {job.targetLanguage}
              </span>{' '}
              · {job.videoFormat?.toUpperCase()} ({formatBytes(job.videoSize)})
              {job.videoDuration ? ` · ${job.videoDuration.toFixed(1)}s` : ''}
            </p>
          </div>

          <div className="flex items-center gap-2">
            {canRetry && (
              <Button
                variant="primary"
                className="gap-2"
                disabled={retryMutation.isPending}
                onClick={() => retryMutation.mutate()}
              >
                <RotateCcw className="h-4 w-4" />
                {retryMutation.isPending ? 'Retrying...' : 'Retry Job'}
              </Button>
            )}
            {canCancel && (
              <Button
                variant="secondary"
                className="gap-2 border-red-500/40 text-red-300 hover:bg-red-500/10"
                disabled={cancelMutation.isPending}
                onClick={() => cancelMutation.mutate()}
              >
                <Ban className="h-4 w-4" />
                {cancelMutation.isPending ? 'Cancelling...' : 'Cancel Job'}
              </Button>
            )}
          </div>
        </div>

        <Card>
          <div className="flex items-center justify-between text-sm">
            <span className="flex items-center gap-2 font-medium">
              Overall Progress
              {progress?.currentStage && isActive
                ? ` · ${progress.currentStage.replace('_', ' ')}`
                : ''}
              {sseConnected && (
                <span className="inline-flex items-center gap-1 rounded-full bg-emerald-500/15 px-2 py-0.5 text-[11px] font-medium text-emerald-300">
                  <Radio className="h-3 w-3 animate-pulse" />
                  Live SSE
                </span>
              )}
            </span>
            <span className="font-mono text-slate-300">{currentPercent}%</span>
          </div>
          <div className="mt-2 h-2.5 overflow-hidden rounded-full bg-muted">
            <div className="h-full bg-primary transition-all" style={{ width: `${currentPercent}%` }} />
          </div>
        </Card>

        {isCompleted && subtitles.length > 0 && (
          <Card>
            <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
              <div>
                <h2 className="flex items-center gap-2 text-sm font-semibold">
                  <FileText className="h-4 w-4 text-emerald-400" />
                  Generated Subtitles Ready
                </h2>
                <p className="mt-1 text-xs text-slate-400">
                  Download timed SRT or WebVTT subtitle files.
                </p>
              </div>
              <div className="flex flex-wrap gap-2">
                <Link to={`/jobs/${job.id}/editor`}>
                  <Button variant="primary" className="gap-2">
                    <Edit3 className="h-4 w-4" />
                    Open Subtitle Editor
                  </Button>
                </Link>
                {subtitles.map((file) => (
                  <Button
                    key={file.id}
                    variant="secondary"
                    className="gap-2"
                    onClick={() =>
                      jobsApi.downloadSubtitle(
                        job.id,
                        file.id,
                        `voxbridge-${job.targetLanguage}.${file.format.toLowerCase()}`
                      )
                    }
                  >
                    <Download className="h-4 w-4" />
                    Download .{file.format}
                  </Button>
                ))}
              </div>
            </div>
          </Card>
        )}

        {isCompleted && (
          <Card>
            <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
              <div>
                <h2 className="flex items-center gap-2 text-sm font-semibold">
                  <Film className="h-4 w-4 text-primary" />
                  Export Video with Embedded Subtitles
                </h2>
                <p className="mt-1 text-xs text-slate-400">
                  Create a new MP4 with switchable soft subtitles or permanently burned-in hard subtitles.
                  Your original video stays untouched.
                </p>
              </div>
              <div className="flex flex-wrap gap-2">
                <Button
                  variant="secondary"
                  disabled={renderMutation.isPending || renderingInProgress}
                  onClick={() => renderMutation.mutate('SOFT')}
                >
                  Render Soft Subtitles
                </Button>
                <Button
                  variant="secondary"
                  disabled={renderMutation.isPending || renderingInProgress}
                  onClick={() => renderMutation.mutate('HARD')}
                >
                  Burn-in Hard Subtitles
                </Button>
              </div>
            </div>

            {renderedVideos.length > 0 && (
              <div className="mt-4 flex flex-wrap gap-2 border-t border-border pt-4">
                {renderedVideos.map((rv) => (
                  <Button
                    key={rv.id}
                    variant="primary"
                    className="gap-2"
                    onClick={() =>
                      jobsApi.downloadRenderedVideo(job.id, rv.id, rv.filename)
                    }
                  >
                    <Download className="h-4 w-4" />
                    Download {rv.renderMode} MP4 ({formatBytes(rv.size)})
                  </Button>
                ))}
              </div>
            )}
          </Card>
        )}

        <div className="grid gap-6 lg:grid-cols-2">
          <Card>
            <h2 className="mb-4 flex items-center gap-2 text-sm font-semibold">
              <Layers className="h-4 w-4 text-primary" />
              Processing Stages
            </h2>
            <div className="space-y-3">
              {stages.map((stage) => (
                <div
                  key={stage.id}
                  className="flex items-center justify-between rounded-lg border border-border bg-slate-950/40 px-4 py-3"
                >
                  <div>
                    <p className="text-sm font-medium">{stage.stageName.replaceAll('_', ' ')}</p>
                    <p className="text-xs text-slate-400">Attempts: {stage.attemptCount}</p>
                    {stage.errorMessage && (
                      <p className="mt-1 text-xs text-red-400">{stage.errorMessage}</p>
                    )}
                  </div>
                  <StatusBadge status={stage.status} />
                </div>
              ))}
            </div>
          </Card>

          <Card>
            <h2 className="mb-4 flex items-center gap-2 text-sm font-semibold">
              <Clock className="h-4 w-4 text-primary" />
              Job Event Log
            </h2>
            {!progress || progress.recentEvents.length === 0 ? (
              <p className="text-sm text-slate-400">No events recorded yet.</p>
            ) : (
              <div className="space-y-3 max-h-96 overflow-y-auto pr-1">
                {progress.recentEvents.map((event) => (
                  <div
                    key={event.id}
                    className="flex items-start gap-3 rounded-lg border border-border bg-slate-950/40 px-4 py-3"
                  >
                    <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0 text-primary" />
                    <div className="min-w-0 flex-1">
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-xs font-semibold text-slate-200">{event.eventType}</span>
                        <span className="text-[11px] text-slate-500">
                          {new Date(event.createdAt).toLocaleTimeString()}
                        </span>
                      </div>
                      <p className="mt-1 text-xs text-slate-400">{event.message}</p>
                    </div>
                  </div>
                ))}
              </div>
            )}
          </Card>
        </div>

        {isCompleted && segments.length > 0 && (
          <Card className="p-0 overflow-hidden">
            <div className="border-b border-border px-6 py-4">
              <h2 className="text-base font-semibold">Transcript vs Translation Preview</h2>
              <p className="mt-0.5 text-xs text-slate-400">
                Side-by-side comparison of original speech and translated segments.
              </p>
            </div>
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <thead className="border-b border-border bg-slate-950/40 text-xs uppercase text-slate-400">
                  <tr>
                    <th className="px-4 py-3 font-medium">#</th>
                    <th className="px-4 py-3 font-medium">Timing</th>
                    <th className="px-4 py-3 font-medium">Original ({job.sourceLanguage})</th>
                    <th className="px-4 py-3 font-medium">Translated ({job.targetLanguage})</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {segments.map((seg) => (
                    <tr key={seg.transcriptSegmentId} className="align-top hover:bg-muted/20">
                      <td className="px-4 py-3 font-mono text-xs text-slate-400">
                        {seg.segmentIndex}
                      </td>
                      <td className="px-4 py-3 whitespace-nowrap font-mono text-xs text-slate-400">
                        {formatTime(seg.startTime)} → {formatTime(seg.endTime)}
                      </td>
                      <td className="px-4 py-3 text-slate-300">{seg.originalText}</td>
                      <td className="px-4 py-3 text-foreground">
                        <p>{seg.translatedText}</p>
                        {seg.needsReview && (
                          <span className="mt-1 inline-flex items-center gap-1 rounded bg-amber-500/15 px-2 py-0.5 text-[11px] font-medium text-amber-300">
                            <AlertTriangle className="h-3 w-3" />
                            Timing review suggested
                          </span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </Card>
        )}
      </div>
    </AppShell>
  );
}
