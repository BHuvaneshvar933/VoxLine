import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { describe, expect, it, vi } from 'vitest';
import { AuthProvider } from '@/features/auth/AuthContext';
import { jobsApi } from '@/api/jobs';
import { SubtitleEditorPage } from './SubtitleEditorPage';

describe('SubtitleEditorPage', () => {
  it('allows editing translated text, saving segment, and regenerating subtitles', async () => {
    vi.spyOn(jobsApi, 'get').mockResolvedValue({
      id: 'job-1',
      videoId: 'vid-1',
      originalFilename: 'demo.mp4',
      videoFormat: 'mp4',
      videoSize: 2048,
      videoDuration: 15,
      sourceLanguage: 'en',
      targetLanguage: 'hi',
      status: 'COMPLETED',
      progress: 100,
      createdAt: '2026-12-19T10:00:00Z',
      updatedAt: '2026-12-19T10:01:00Z',
      stages: [],
    });

    vi.spyOn(jobsApi, 'getTranslation').mockResolvedValue([
      {
        transcriptSegmentId: 'seg-1',
        translatedSegmentId: 'tr-1',
        segmentIndex: 1,
        startTime: 0.5,
        endTime: 3.0,
        originalText: 'Hello world.',
        translatedText: 'नमस्ते दुनिया।',
        needsReview: false,
      },
    ]);

    vi.spyOn(jobsApi, 'listSubtitles').mockResolvedValue([
      { id: 'f1', format: 'SRT', filename: 'subtitles.srt', createdAt: '2026-12-19T10:01:00Z' },
    ]);

    vi.spyOn(jobsApi, 'fetchVideoBlobUrl').mockResolvedValue('blob:http://localhost/video');

    const updateSpy = vi.spyOn(jobsApi, 'updateSegment').mockResolvedValue({
      transcriptSegmentId: 'seg-1',
      translatedSegmentId: 'tr-1',
      segmentIndex: 1,
      startTime: 0.5,
      endTime: 3.0,
      originalText: 'Hello world.',
      translatedText: 'अपडेट किया गया टेक्स्ट',
      needsReview: false,
    });

    const regenSpy = vi.spyOn(jobsApi, 'regenerateSubtitles').mockResolvedValue([
      { id: 'f1', format: 'SRT', filename: 'subtitles.srt', createdAt: '2026-12-19T10:02:00Z' },
    ]);

    const queryClient = new QueryClient();
    render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <MemoryRouter initialEntries={['/jobs/job-1/editor']}>
            <Routes>
              <Route path="/jobs/:jobId/editor" element={<SubtitleEditorPage />} />
            </Routes>
          </MemoryRouter>
        </AuthProvider>
      </QueryClientProvider>
    );

    const textarea = await screen.findByLabelText(/translated segment 1/i);
    fireEvent.change(textarea, { target: { value: 'अपडेट किया गया टेक्स्ट' } });

    const saveBtn = screen.getByRole('button', { name: /^save$/i });
    fireEvent.click(saveBtn);

    await waitFor(() => {
      expect(updateSpy).toHaveBeenCalledWith('job-1', 'seg-1', 'अपडेट किया गया टेक्स्ट');
    });

    fireEvent.click(screen.getByRole('button', { name: /regenerate srt \/ vtt/i }));
    await waitFor(() => {
      expect(regenSpy).toHaveBeenCalledWith('job-1');
    });
  });
});
