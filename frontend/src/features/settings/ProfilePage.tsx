import { useState } from 'react';
import { Check, Settings, User as UserIcon } from 'lucide-react';
import { AppShell } from '@/components/AppShell';
import { Card } from '@/components/ui/Card';
import { Button } from '@/components/ui/Button';
import { useAuth } from '@/features/auth/AuthContext';
import { LANGUAGE_OPTIONS } from '@/types/jobs';

export const DEFAULT_SOURCE_LANG_KEY = 'voxbridge_default_source_lang';
export const DEFAULT_TARGET_LANG_KEY = 'voxbridge_default_target_lang';

export function ProfilePage() {
  const { user } = useAuth();
  const [defaultSource, setDefaultSource] = useState(
    () => localStorage.getItem(DEFAULT_SOURCE_LANG_KEY) ?? 'en'
  );
  const [defaultTarget, setDefaultTarget] = useState(
    () => localStorage.getItem(DEFAULT_TARGET_LANG_KEY) ?? 'hi'
  );
  const [saved, setSaved] = useState(false);

  const handleSavePreferences = () => {
    localStorage.setItem(DEFAULT_SOURCE_LANG_KEY, defaultSource);
    localStorage.setItem(DEFAULT_TARGET_LANG_KEY, defaultTarget);
    setSaved(true);
    setTimeout(() => setSaved(false), 2500);
  };

  return (
    <AppShell>
      <div className="mx-auto max-w-3xl space-y-6">
        <div>
          <h1 className="text-2xl font-bold tracking-tight">Profile &amp; Settings</h1>
          <p className="mt-1 text-sm text-slate-400">
            Account details and default subtitle translation preferences.
          </p>
        </div>

        <Card className="space-y-4">
          <h2 className="flex items-center gap-2 text-sm font-semibold">
            <UserIcon className="h-4 w-4 text-primary" />
            Account Information
          </h2>

          <div className="grid gap-4 sm:grid-cols-2 text-sm">
            <div>
              <p className="text-xs text-slate-400">Name</p>
              <p className="mt-0.5 font-medium">{user?.name}</p>
            </div>
            <div>
              <p className="text-xs text-slate-400">Email</p>
              <p className="mt-0.5 font-medium">{user?.email}</p>
            </div>
            <div>
              <p className="text-xs text-slate-400">User ID</p>
              <p className="mt-0.5 font-mono text-xs text-slate-300">{user?.id}</p>
            </div>
            <div>
              <p className="text-xs text-slate-400">Member Since</p>
              <p className="mt-0.5 text-slate-300">
                {user?.createdAt ? new Date(user.createdAt).toLocaleDateString() : '-'}
              </p>
            </div>
          </div>
        </Card>

        <Card className="space-y-4">
          <h2 className="flex items-center gap-2 text-sm font-semibold">
            <Settings className="h-4 w-4 text-primary" />
            Default Translation Preferences
          </h2>

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <label htmlFor="prefSource" className="block text-sm font-medium text-slate-300">
                Default Source Language
              </label>
              <select
                id="prefSource"
                value={defaultSource}
                onChange={(e) => setDefaultSource(e.target.value)}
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
              <label htmlFor="prefTarget" className="block text-sm font-medium text-slate-300">
                Default Target Language
              </label>
              <select
                id="prefTarget"
                value={defaultTarget}
                onChange={(e) => setDefaultTarget(e.target.value)}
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

          <div className="flex items-center justify-end gap-3">
            {saved && (
              <span className="inline-flex items-center gap-1 text-xs text-emerald-400">
                <Check className="h-3.5 w-3.5" />
                Preferences saved
              </span>
            )}
            <Button onClick={handleSavePreferences}>Save Preferences</Button>
          </div>
        </Card>
      </div>
    </AppShell>
  );
}
