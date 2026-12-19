import { useEffect, useState } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { TOKEN_STORAGE_KEY } from '@/api/client';
import type { JobProgressResponse } from '@/types/jobs';

const API_BASE_URL = import.meta.env.VITE_API_BASE_URL ?? 'http://localhost:8080/api/v1';

/**
 * Subscribes to authenticated Server-Sent Events at /api/v1/jobs/{jobId}/events
 * and pushes real-time JobProgressResponse snapshots into TanStack Query cache.
 */
export function useJobEventsStream(jobId: string | undefined, enabled: boolean) {
  const queryClient = useQueryClient();
  const [connected, setConnected] = useState(false);

  useEffect(() => {
    if (!jobId || !enabled) {
      setConnected(false);
      return;
    }

    const token = localStorage.getItem(TOKEN_STORAGE_KEY);
    if (!token) {
      return;
    }

    const controller = new AbortController();

    async function connect() {
      try {
        const response = await fetch(`${API_BASE_URL}/jobs/${jobId}/events`, {
          headers: {
            Authorization: `Bearer ${token}`,
            Accept: 'text/event-stream',
          },
          signal: controller.signal,
        });

        if (!response.ok || !response.body) {
          setConnected(false);
          return;
        }

        setConnected(true);
        const reader = response.body.getReader();
        const decoder = new TextDecoder();
        let buffer = '';

        while (true) {
          const { done, value } = await reader.read();
          if (done) break;

          buffer += decoder.decode(value, { stream: true });
          const frames = buffer.split('\n\n');
          buffer = frames.pop() ?? '';

          for (const frame of frames) {
            const dataLine = frame
              .split('\n')
              .find((line) => line.startsWith('data:'));
            if (!dataLine) continue;

            const jsonStr = dataLine.slice(5).trim();
            if (!jsonStr) continue;

            try {
              const payload = JSON.parse(jsonStr) as JobProgressResponse;
              queryClient.setQueryData(['job-progress', jobId], payload);
              queryClient.invalidateQueries({ queryKey: ['job', jobId] });
              queryClient.invalidateQueries({ queryKey: ['jobs'] });
            } catch {
              // Ignore malformed heartbeat/comment frames
            }
          }
        }
      } catch {
        // Ignore abort errors on unmount
      } finally {
        setConnected(false);
      }
    }

    connect();

    return () => {
      controller.abort();
      setConnected(false);
    };
  }, [jobId, enabled, queryClient]);

  return { connected };
}
