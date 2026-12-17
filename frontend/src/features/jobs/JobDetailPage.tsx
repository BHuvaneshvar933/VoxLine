import { Link, useParams } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowLeft, Ban, CheckCircle2, Clock, Layers } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { Card } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { formatBytes, StatusBadge } from '@/components/StatusBadge';
import { jobsApi } from '@/api/jobs';

export function JobDetailPage() {
  const { jobId } = useParams<{ jobId: string }>();
  const queryClient = useQueryClient();

  const { data: job, isLoading } = useQuery({
    queryKey: ['job', jobId],
    queryFn: () => jobsApi.get(jobId!),
    enabled: Boolean(jobId),
  });

  const { data: progress } = useQuery({
    queryKey: ['job-progress', jobId],
    queryFn: () => jobsApi.getProgress(jobId!),
    enabled: Boolean(jobId),
  });

  const cancelMutation = useMutation({
    mutationFn: () => jobsApi.cancel(jobId!),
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
        <Card className="text-center space-y-3">
          <p className="text-sm text-red-400">Job not found or access denied.</p>
          <Link to="/dashboard">
            <Button variant="secondary">Back to Dashboard</Button>
          </Link>
        </Card>
      </AppShell>
    );
  }

  const canCancel = job.status !== 'COMPLETED' && job.status !== 'CANCELLED';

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
            </p>
          </div>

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

        <Card>
          <div className="flex items-center justify-between text-sm">
            <span className="font-medium">Overall Progress</span>
            <span className="font-mono text-slate-300">{progress?.progress ?? job.progress}%</span>
          </div>
          <div className="mt-2 h-2.5 overflow-hidden rounded-full bg-muted">
            <div
              className="h-full bg-primary transition-all"
              style={{ width: `${progress?.progress ?? job.progress}%` }}
            />
          </div>
          {job.status === 'QUEUED' && (
            <p className="mt-3 text-xs text-amber-300/90">
              Job is queued and persisted in PostgreSQL. Automated FFmpeg + AI pipeline execution
              connects in Phase 3.
            </p>
          )}
        </Card>

        <div className="grid gap-6 lg:grid-cols-2">
          <Card>
            <h2 className="mb-4 flex items-center gap-2 text-sm font-semibold">
              <Layers className="h-4 w-4 text-primary" />
              Processing Stages
            </h2>
            <div className="space-y-3">
              {job.stages.map((stage) => (
                <div
                  key={stage.id}
                  className="flex items-center justify-between rounded-lg border border-border bg-slate-950/40 px-4 py-3"
                >
                  <div>
                    <p className="text-sm font-medium">{stage.stageName.replace('_', ' ')}</p>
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
              <div className="space-y-3">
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
      </div>
    </AppShell>
  );
}
