package com.example.ragbilibili.dto.response;

import lombok.Data;

/**
 * 视频导入任务响应。
 */
@Data
public class ImportVideoTaskResponse {
    private Long taskId;
    private Long videoId;
    private String bvid;
    private String status;
    private String failReason;
    private String createTime;
    private VideoResponse video;
}
