import { render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { describe, expect, it, vi } from 'vitest';
import { AuthProvider } from '@/features/auth/AuthContext';
import { jobsApi } from '@/api/jobs';
import { JobDetailPage } from './JobDetailPage';

describe('JobDetailPage', () => {
  it('displays download buttons and transcript comparison when job is completed', async () => {
    vi.spyOn(jobsApi, 'get').mockResolvedValue({
      id: 'job-1',
      videoId: 'vid-1',
      originalFilename: 'lecture.mp4',
      videoFormat: 'mp4',
      videoSize: 1024,
      videoDuration: 30,
      sourceLanguage: 'en',
      targetLanguage: 'hi',
      status: 'COMPLETED',
      progress: 100,
      createdAt: '2026-12-18T10:00:00Z',
      updatedAt: '2026-12-18T10:01:00Z',
      stages: [],
    });
    vi.spyOn(jobsApi, 'getProgress').mockResolvedValue({
      jobId: 'job-1',
      status: 'COMPLETED',
      progress: 100,
      currentStage: null,
      updatedAt: '2026-12-18T10:01:00Z',
      stages: [],
      recentEvents: [],
    });
    vi.spyOn(jobsApi, 'listSubtitles').mockResolvedValue([
      { id: 'f1', format: 'SRT', filename: 'subtitles.srt', createdAt: '2026-12-18T10:01:00Z' },
      { id: 'f2', format: 'VTT', filename: 'subtitles.vtt', createdAt: '2026-12-18T10:01:00Z' },
    ]);
    vi.spyOn(jobsApi, 'listRenderedVideos').mockResolvedValue([]);
    vi.spyOn(jobsApi, 'getTranslation').mockResolvedValue([
      {
        transcriptSegmentId: 'seg-1',
        translatedSegmentId: 'tr-1',
        segmentIndex: 1,
        startTime: 0.5,
        endTime: 2.8,
        originalText: 'Welcome to VoxBridge.',
        translatedText: 'VoxBridge में स्वागत है।',
        needsReview: false,
      },
    ]);

    const queryClient = new QueryClient();
    render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <MemoryRouter initialEntries={['/jobs/job-1']}>
            <Routes>
              <Route path="/jobs/:jobId" element={<JobDetailPage />} />
            </Routes>
          </MemoryRouter>
        </AuthProvider>
      </QueryClientProvider>
    );

    await waitFor(() => {
      expect(screen.getByText('lecture.mp4')).toBeInTheDocument();
      expect(screen.getByRole('button', { name: /download \.srt/i })).toBeInTheDocument();
      expect(screen.getByRole('button', { name: /download \.vtt/i })).toBeInTheDocument();
      expect(screen.getByText('Welcome to VoxBridge.')).toBeInTheDocument();
      expect(screen.getByText('VoxBridge में स्वागत है।')).toBeInTheDocument();
    });
  });
});
