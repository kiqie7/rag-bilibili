package com.example.ragbilibili.service.impl;

import com.example.ragbilibili.entity.Video;
import com.example.ragbilibili.enums.VideoStatus;
import com.example.ragbilibili.mapper.ChunkMapper;
import com.example.ragbilibili.mapper.VectorMappingMapper;
import com.example.ragbilibili.mapper.VideoMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class VideoImportTxServiceTest {

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private ChunkMapper chunkMapper;

    @Mock
    private VectorMappingMapper vectorMappingMapper;

    @InjectMocks
    private VideoImportTxService videoImportTxService;

    @Test
    void finalizeImportSuccessShouldUpdateVideoTitleAndDescriptionFromPreparedData() {
        Video video = new Video();
        video.setId(100L);
        video.setUserId(1L);
        video.setBvid("BV1KMwgeKECx");
        video.setTitle("导入任务 BV1KMwgeKECx");
        video.setDescription(null);
        video.setImportTime(LocalDateTime.now());
        video.setStatus(VideoStatus.IMPORTING.getCode());

        PreparedVideoImportData prepared = new PreparedVideoImportData(
                "BV1KMwgeKECx",
                "真实视频标题",
                "真实视频简介",
                List.of(),
                List.of("1_BV1KMwgeKECx_0"),
                List.of(new PreparedVideoImportData.PreparedChunkPayload(
                        0,
                        1,
                        "字幕片段",
                        "1_BV1KMwgeKECx_0"
                ))
        );

        videoImportTxService.finalizeImportSuccess(video, 1L, prepared);

        ArgumentCaptor<Video> videoCaptor = ArgumentCaptor.forClass(Video.class);
        verify(chunkMapper).batchInsert(any());
        verify(vectorMappingMapper).batchInsert(any());
        verify(videoMapper).update(videoCaptor.capture());
        Video updatedVideo = videoCaptor.getValue();
        assertEquals("真实视频标题", updatedVideo.getTitle());
        assertEquals("真实视频简介", updatedVideo.getDescription());
        assertEquals(VideoStatus.SUCCESS.getCode(), updatedVideo.getStatus());
    }
}
