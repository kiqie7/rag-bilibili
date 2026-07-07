package com.example.ragbilibili.service;

import com.example.ragbilibili.dto.request.ImportVideoRequest;
import com.example.ragbilibili.dto.response.ImportVideoTaskResponse;
import com.example.ragbilibili.dto.response.VideoResponse;
import java.util.List;

/**
 * 视频服务接口
 */
public interface VideoService {
    /**
     * 提交视频导入任务
     */
    ImportVideoTaskResponse importVideo(ImportVideoRequest request, Long userId);

    /**
     * 获取导入任务状态
     */
    ImportVideoTaskResponse getImportTask(Long taskId, Long userId);

    /**
     * 获取用户视频列表
     */
    List<VideoResponse> listVideos(Long userId);

    /**
     * 获取视频详情
     */
    VideoResponse getVideo(Long videoId, Long userId);

    /**
     * 删除视频（级联删除分片、向量、会话）
     */
    void deleteVideo(Long videoId, Long userId);
}
