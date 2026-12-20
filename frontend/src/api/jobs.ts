import { apiClient } from './client';
import type {
  CreateJobPayload,
  JobProgressResponse,
  JobResponse,
  RenderMode,
  RenderedVideoResponse,
  SubtitleFileResponse,
  TranslatedSegmentResponse,
} from '@/types/jobs';

export const jobsApi = {
  create: async (payload: CreateJobPayload): Promise<JobResponse> => {
    const { data } = await apiClient.post<JobResponse>('/jobs', payload);
    return data;
  },

  list: async (): Promise<JobResponse[]> => {
    const { data } = await apiClient.get<JobResponse[]>('/jobs');
    return data;
  },

  get: async (jobId: string): Promise<JobResponse> => {
    const { data } = await apiClient.get<JobResponse>(`/jobs/${jobId}`);
    return data;
  },

  getProgress: async (jobId: string): Promise<JobProgressResponse> => {
    const { data } = await apiClient.get<JobProgressResponse>(`/jobs/${jobId}/progress`);
    return data;
  },

  retry: async (jobId: string): Promise<JobResponse> => {
    const { data } = await apiClient.post<JobResponse>(`/jobs/${jobId}/retry`);
    return data;
  },

  cancel: async (jobId: string): Promise<JobResponse> => {
    const { data } = await apiClient.post<JobResponse>(`/jobs/${jobId}/cancel`);
    return data;
  },

  getTranslation: async (jobId: string): Promise<TranslatedSegmentResponse[]> => {
    const { data } = await apiClient.get<TranslatedSegmentResponse[]>(`/jobs/${jobId}/translation`);
    return data;
  },

  listSubtitles: async (jobId: string): Promise<SubtitleFileResponse[]> => {
    const { data } = await apiClient.get<SubtitleFileResponse[]>(`/jobs/${jobId}/subtitles`);
    return data;
  },

  updateSegment: async (
    jobId: string,
    segmentId: string,
    translatedText: string
  ): Promise<TranslatedSegmentResponse> => {
    const { data } = await apiClient.patch<TranslatedSegmentResponse>(
      `/jobs/${jobId}/segments/${segmentId}`,
      { translatedText }
    );
    return data;
  },

  regenerateSubtitles: async (jobId: string): Promise<SubtitleFileResponse[]> => {
    const { data } = await apiClient.post<SubtitleFileResponse[]>(`/jobs/${jobId}/subtitles/regenerate`);
    return data;
  },

  fetchVideoBlobUrl: async (jobId: string): Promise<string> => {
    const response = await apiClient.get<Blob>(`/jobs/${jobId}/video`, {
      responseType: 'blob',
    });
    return window.URL.createObjectURL(response.data);
  },

  downloadSubtitle: async (jobId: string, fileId: string, filename: string): Promise<void> => {
    const response = await apiClient.get<Blob>(`/jobs/${jobId}/download/${fileId}`, {
      responseType: 'blob',
    });
    const url = window.URL.createObjectURL(response.data);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
    window.URL.revokeObjectURL(url);
  },

  startRender: async (jobId: string, mode: RenderMode): Promise<void> => {
    await apiClient.post(`/jobs/${jobId}/render`, { mode });
  },

  listRenderedVideos: async (jobId: string): Promise<RenderedVideoResponse[]> => {
    const { data } = await apiClient.get<RenderedVideoResponse[]>(`/jobs/${jobId}/rendered`);
    return data;
  },

  downloadRenderedVideo: async (jobId: string, renderId: string, filename: string): Promise<void> => {
    const response = await apiClient.get<Blob>(`/jobs/${jobId}/rendered/${renderId}/download`, {
      responseType: 'blob',
    });
    const url = window.URL.createObjectURL(response.data);
    const anchor = document.createElement('a');
    anchor.href = url;
    anchor.download = filename;
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
    window.URL.revokeObjectURL(url);
  },
};
