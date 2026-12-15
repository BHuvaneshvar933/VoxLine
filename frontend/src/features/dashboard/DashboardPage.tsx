import { CheckCircle2, Layers, ShieldCheck, UploadCloud } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { Card } from '@/components/ui/Card';
import { useAuth } from '@/features/auth/AuthContext';

export function DashboardPage() {
  const { user } = useAuth();

  return (
    <AppShell>
      <div className="space-y-6">
        <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
          <div>
            <h1 className="text-2xl font-bold tracking-tight">Welcome, {user?.name}</h1>
            <p className="mt-1 text-sm text-slate-400">
              Phase 1 foundation is active. Authentication and workspace session are verified.
            </p>
          </div>
        </div>

        <div className="grid gap-4 md:grid-cols-3">
          <Card>
            <div className="flex items-start gap-3">
              <ShieldCheck className="mt-0.5 h-5 w-5 text-emerald-400" />
              <div>
                <h2 className="text-sm font-semibold">JWT Auth Active</h2>
                <p className="mt-1 text-xs text-slate-400">
                  Stateless Spring Security session linked to {user?.email}.
                </p>
              </div>
            </div>
          </Card>

          <Card>
            <div className="flex items-start gap-3">
              <UploadCloud className="mt-0.5 h-5 w-5 text-primary" />
              <div>
                <h2 className="text-sm font-semibold">Next: Phase 2 Upload</h2>
                <p className="mt-1 text-xs text-slate-400">
                  Streaming MinIO/OCI object storage and processing job creation.
                </p>
              </div>
            </div>
          </Card>

          <Card>
            <div className="flex items-start gap-3">
              <Layers className="mt-0.5 h-5 w-5 text-slate-400" />
              <div>
                <h2 className="text-sm font-semibold">Pipeline Status</h2>
                <p className="mt-1 text-xs text-slate-400">
                  No translation jobs yet — job history table unlocks in Phase 2.
                </p>
              </div>
            </div>
          </Card>
        </div>

        <Card>
          <div className="flex items-center gap-2 text-sm font-medium text-emerald-400">
            <CheckCircle2 className="h-4 w-4" />
            Phase 1 Milestone Ready
          </div>
          <p className="mt-2 text-sm text-slate-400">
            Your user record is persisted in PostgreSQL via Flyway migrations, and your API requests
            are authenticated with Bearer JWT tokens.
          </p>
        </Card>
      </div>
    </AppShell>
  );
}
