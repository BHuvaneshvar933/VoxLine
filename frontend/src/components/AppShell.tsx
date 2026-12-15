import { type ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { Captions, LayoutDashboard, LogOut, Upload } from 'lucide-react';
import { useAuth } from '@/features/auth/AuthContext';
import { Button } from '@/components/ui/Button';

export function AppShell({ children }: { children: ReactNode }) {
  const { user, logout } = useAuth();

  return (
    <div className="min-h-screen bg-background text-foreground">
      <header className="border-b border-border bg-card/70 backdrop-blur">
        <div className="mx-auto flex max-w-6xl items-center justify-between px-4 py-3.5 sm:px-6">
          <Link to="/dashboard" className="flex items-center gap-2.5">
            <div className="flex h-9 w-9 items-center justify-center rounded-lg bg-primary/15 text-primary">
              <Captions className="h-5 w-5" />
            </div>
            <div>
              <span className="text-base font-semibold tracking-tight">VoxBridge</span>
              <span className="ml-2 rounded bg-muted px-1.5 py-0.5 text-[10px] font-medium text-slate-300">
                v0.1
              </span>
            </div>
          </Link>

          <nav className="hidden items-center gap-1 md:flex">
            <Link
              to="/dashboard"
              className="flex items-center gap-2 rounded-lg px-3 py-1.5 text-sm font-medium text-slate-200 hover:bg-muted"
            >
              <LayoutDashboard className="h-4 w-4" />
              Dashboard
            </Link>
            <span
              title="Available in Phase 2"
              className="flex cursor-not-allowed items-center gap-2 rounded-lg px-3 py-1.5 text-sm font-medium text-slate-500"
            >
              <Upload className="h-4 w-4" />
              Upload (Phase 2)
            </span>
          </nav>

          <div className="flex items-center gap-3">
            {user && (
              <div className="hidden text-right sm:block">
                <p className="text-sm font-medium leading-none">{user.name}</p>
                <p className="mt-1 text-xs text-slate-400">{user.email}</p>
              </div>
            )}
            <Button variant="secondary" onClick={logout} className="gap-1.5 px-3 py-1.5 text-xs">
              <LogOut className="h-3.5 w-3.5" />
              Sign out
            </Button>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-6xl px-4 py-8 sm:px-6">{children}</main>
    </div>
  );
}
