import type { JobStatus, StageStatus } from '@/types/jobs';

const JOB_STYLES: Record<JobStatus, string> = {
  UPLOADED: 'bg-slate-500/15 text-slate-300 border-slate-500/30',
  QUEUED: 'bg-amber-500/15 text-amber-300 border-amber-500/30',
  PROCESSING: 'bg-blue-500/15 text-blue-300 border-blue-500/30',
  COMPLETED: 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30',
  FAILED: 'bg-red-500/15 text-red-300 border-red-500/30',
  CANCELLED: 'bg-zinc-500/15 text-zinc-400 border-zinc-500/30',
};

const STAGE_STYLES: Record<StageStatus, string> = {
  PENDING: 'bg-slate-500/15 text-slate-300 border-slate-500/30',
  IN_PROGRESS: 'bg-blue-500/15 text-blue-300 border-blue-500/30',
  COMPLETED: 'bg-emerald-500/15 text-emerald-300 border-emerald-500/30',
  FAILED: 'bg-red-500/15 text-red-300 border-red-500/30',
  SKIPPED: 'bg-amber-500/15 text-amber-300 border-amber-500/30',
  CANCELLED: 'bg-zinc-500/15 text-zinc-400 border-zinc-500/30',
};

export function StatusBadge({ status }: { status: JobStatus | StageStatus }) {
  const style =
    (JOB_STYLES as Record<string, string>)[status] ??
    (STAGE_STYLES as Record<string, string>)[status] ??
    'bg-muted text-slate-300 border-border';

  return (
    <span className={`inline-flex items-center rounded-full border px-2.5 py-0.5 text-xs font-medium ${style}`}>
      {status.replace('_', ' ')}
    </span>
  );
}

export function formatBytes(bytes: number): string {
  if (!bytes) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB'];
  const i = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1);
  return `${(bytes / Math.pow(1024, i)).toFixed(i === 0 ? 0 : 1)} ${units[i]}`;
}
