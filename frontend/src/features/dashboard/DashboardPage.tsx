import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ArrowRight, Ban, Clock, Film, Plus } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { Card } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { formatBytes, StatusBadge } from '@/components/StatusBadge';
import { jobsApi } from '@/api/jobs';
import { useAuth } from '@/features/auth/AuthContext';

export function DashboardPage() {
  const { user } = useAuth();
  const queryClient = useQueryClient();

  const { data: jobs = [], isLoading, error } = useQuery({
    queryKey: ['jobs'],
    queryFn: jobsApi.list,
  });

  const cancelMutation = useMutation({
    mutationFn: jobsApi.cancel,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['jobs'] });
    },
  });

  const activeCount = jobs.filter((j) => j.status === 'QUEUED' || j.status === 'PROCESSING').length;
  const completedCount = jobs.filter((j) => j.status === 'COMPLETED').length;

  return (
    <AppShell>
      <div className="space-y-6">
        <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
          <div>
            <h1 className="text-2xl font-bold tracking-tight">Welcome, {user?.name}</h1>
            <p className="mt-1 text-sm text-slate-400">
              Manage your uploaded videos and translation jobs.
            </p>
          </div>
          <Link to="/upload">
            <Button className="gap-2">
              <Plus className="h-4 w-4" />
              New Translation
            </Button>
          </Link>
        </div>

        <div className="grid gap-4 sm:grid-cols-3">
          <Card>
            <p className="text-xs font-medium uppercase tracking-wider text-slate-400">Total Jobs</p>
            <p className="mt-2 text-2xl font-bold">{jobs.length}</p>
          </Card>
          <Card>
            <p className="text-xs font-medium uppercase tracking-wider text-slate-400">Queued / Active</p>
            <p className="mt-2 text-2xl font-bold text-amber-400">{activeCount}</p>
          </Card>
          <Card>
            <p className="text-xs font-medium uppercase tracking-wider text-slate-400">Completed</p>
            <p className="mt-2 text-2xl font-bold text-emerald-400">{completedCount}</p>
          </Card>
        </div>

        <Card className="p-0 overflow-hidden">
          <div className="border-b border-border px-6 py-4">
            <h2 className="text-base font-semibold">Recent Jobs</h2>
          </div>

          {isLoading ? (
            <div className="p-8 text-center text-sm text-slate-400">Loading your jobs...</div>
          ) : error ? (
            <div className="p-8 text-center text-sm text-red-400">Failed to load jobs.</div>
          ) : jobs.length === 0 ? (
            <div className="p-10 text-center space-y-3">
              <Film className="mx-auto h-10 w-10 text-slate-500" />
              <p className="text-sm font-medium text-slate-200">No translation jobs yet</p>
              <p className="text-xs text-slate-400">
                Upload an MP4, MOV, or MKV video to create your first job.
              </p>
              <div className="pt-2">
                <Link to="/upload">
                  <Button variant="secondary" className="gap-2">
                    <Plus className="h-4 w-4" />
                    Upload Video
                  </Button>
                </Link>
              </div>
            </div>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full text-left text-sm">
                <thead className="border-b border-border bg-slate-950/40 text-xs uppercase text-slate-400">
                  <tr>
                    <th className="px-6 py-3 font-medium">Video</th>
                    <th className="px-6 py-3 font-medium">Languages</th>
                    <th className="px-6 py-3 font-medium">Status</th>
                    <th className="px-6 py-3 font-medium">Progress</th>
                    <th className="px-6 py-3 font-medium">Created</th>
                    <th className="px-6 py-3 text-right font-medium">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {jobs.map((job) => {
                    const canCancel = job.status !== 'COMPLETED' && job.status !== 'CANCELLED';
                    return (
                      <tr key={job.id} className="hover:bg-muted/30">
                        <td className="px-6 py-4">
                          <div className="font-medium text-foreground">
                            {job.originalFilename ?? job.videoId}
                          </div>
                          <div className="mt-0.5 text-xs text-slate-400">
                            {job.videoFormat?.toUpperCase()} · {formatBytes(job.videoSize)}
                          </div>
                        </td>
                        <td className="px-6 py-4 font-mono text-xs uppercase text-slate-300">
                          {job.sourceLanguage} → {job.targetLanguage}
                        </td>
                        <td className="px-6 py-4">
                          <StatusBadge status={job.status} />
                        </td>
                        <td className="px-6 py-4">
                          <div className="flex items-center gap-2">
                            <div className="h-1.5 w-20 overflow-hidden rounded-full bg-muted">
                              <div
                                className="h-full bg-primary"
                                style={{ width: `${job.progress}%` }}
                              />
                            </div>
                            <span className="text-xs text-slate-400">{job.progress}%</span>
                          </div>
                        </td>
                        <td className="px-6 py-4 text-xs text-slate-400">
                          <span className="inline-flex items-center gap-1">
                            <Clock className="h-3.5 w-3.5" />
                            {new Date(job.createdAt).toLocaleString()}
                          </span>
                        </td>
                        <td className="px-6 py-4 text-right">
                          <div className="inline-flex items-center gap-2">
                            {canCancel && (
                              <Button
                                variant="ghost"
                                className="px-2.5 py-1 text-xs text-red-400 hover:text-red-300"
                                disabled={cancelMutation.isPending}
                                onClick={() => cancelMutation.mutate(job.id)}
                              >
                                <Ban className="mr-1 h-3.5 w-3.5" />
                                Cancel
                              </Button>
                            )}
                            <Link to={`/jobs/${job.id}`}>
                              <Button variant="secondary" className="gap-1 px-2.5 py-1 text-xs">
                                Details
                                <ArrowRight className="h-3.5 w-3.5" />
                              </Button>
                            </Link>
                          </div>
                        </td>
                      </tr>
                    );
                  })}
                </tbody>
              </table>
            </div>
          )}
        </Card>
      </div>
    </AppShell>
  );
}
