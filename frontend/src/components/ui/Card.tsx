import { type ReactNode } from 'react';
import { twMerge } from 'tailwind-merge';

export function Card({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <div className={twMerge('rounded-xl border border-border bg-card p-6 shadow-xl shadow-black/20', className)}>
      {children}
    </div>
  );
}
