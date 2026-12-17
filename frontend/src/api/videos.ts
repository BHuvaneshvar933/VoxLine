import { apiClient } from './client';
import type { VideoUploadResponse } from '@/types/jobs';

export const videosApi = {
  upload: async (
    file: File,
    onProgress?: (percent: number) => void
  ): Promise<VideoUploadResponse> => {
    const formData = new FormData();
    formData.append('file', file);

    const { data } = await apiClient.post<VideoUploadResponse>('/videos/upload', formData, {
      headers: {
        'Content-Type': 'multipart/form-data',
      },
      onUploadProgress: (event) => {
        if (onProgress && event.total) {
          onProgress(Math.round((event.loaded * 100) / event.total));
        }
      },
    });
    return data;
  },

  list: async (): Promise<VideoUploadResponse[]> => {
    const { data } = await apiClient.get<VideoUploadResponse[]>('/videos');
    return data;
  },
};
