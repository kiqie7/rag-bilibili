package com.example.ragbilibili.service.impl;

import com.alibaba.cloud.ai.reader.bilibili.BilibiliDocumentReader;
import com.alibaba.cloud.ai.reader.bilibili.BilibiliVideoInfoCache;
import com.example.ragbilibili.config.SubtitleProbeProperties;
import com.example.ragbilibili.dto.request.ImportVideoRequest;
import com.example.ragbilibili.dto.response.ImportVideoTaskResponse;
import com.example.ragbilibili.entity.Video;
import com.example.ragbilibili.enums.VideoStatus;
import com.example.ragbilibili.mapper.ChunkMapper;
import com.example.ragbilibili.mapper.VideoMapper;
import com.example.ragbilibili.probe.PlaywrightSubtitleProbeService;
import com.example.ragbilibili.probe.SubtitleProbeResult;
import com.example.ragbilibili.redis.RedisImportLockService;
import com.example.ragbilibili.redis.RedisUserRateLimiter;
import com.example.ragbilibili.transformer.SubtitleCleaningTransformer;
import com.example.ragbilibili.vectorstore.dashvector.DashVectorStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.core.task.TaskExecutor;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class VideoServiceImplTest {

    @Mock
    private VideoMapper videoMapper;

    @Mock
    private ChunkMapper chunkMapper;

    @Mock
    private TokenTextSplitter tokenTextSplitter;

    @Mock
    private SubtitleCleaningTransformer subtitleCleaningTransformer;

    @Mock
    private DashVectorStore dashVectorStore;

    @Mock
    private VideoStatusWriter videoStatusWriter;

    @Mock
    private VideoImportTxService videoImportTxService;

    @Mock
    private VideoDeleteTxService videoDeleteTxService;

    @Mock
    private PlaywrightSubtitleProbeService subtitleProbeService;

    @Mock
    private SubtitleProbeProperties subtitleProbeProperties;

    @Mock
    private TaskExecutor videoImportTaskExecutor;

    @Mock
    private RedisImportLockService redisImportLockService;

    @Mock
    private RedisUserRateLimiter redisUserRateLimiter;

    @Mock
    private BilibiliVideoInfoCache bilibiliVideoInfoCache;

    @InjectMocks
    private VideoServiceImpl videoService;

    @Test
    void importVideoShouldCreateTaskAndSubmitBackgroundJob() {
        when(redisImportLockService.tryLock(eq(1L), eq("BV1KMwgeKECx"), any()))
                .thenReturn(true);
        when(videoImportTxService.createImportingVideo(eq("BV1KMwgeKECx"), eq(1L)))
                .thenReturn(importingVideo());

        ImportVideoTaskResponse response = videoService.importVideo(buildRequest(), 1L);

        assertEquals(100L, response.getTaskId());
        assertEquals(100L, response.getVideoId());
        assertEquals("BV1KMwgeKECx", response.getBvid());
        assertEquals(VideoStatus.IMPORTING.getCode(), response.getStatus());
        assertNotNull(response.getVideo());
        verify(videoImportTxService, times(1)).createImportingVideo("BV1KMwgeKECx", 1L);
        verify(videoImportTaskExecutor, times(1)).execute(any(Runnable.class));
        verify(dashVectorStore, never()).add(any());
    }

    @Test
    void importVideoShouldReturnExistingTaskWhenSameVideoExists() {
        when(videoMapper.selectByUserIdAndBvid(1L, "BV1KMwgeKECx")).thenReturn(importingVideo());

        ImportVideoTaskResponse response = videoService.importVideo(buildRequest(), 1L);

        assertEquals(100L, response.getTaskId());
        assertEquals("BV1KMwgeKECx", response.getBvid());
        assertEquals(VideoStatus.IMPORTING.getCode(), response.getStatus());
        verify(redisImportLockService, never()).tryLock(any(), any(), any());
        verify(videoImportTxService, never()).createImportingVideo(any(), any());
        verify(videoImportTaskExecutor, never()).execute(any());
    }

    @Test
    void getImportTaskShouldReturnCurrentVideoStatus() {
        Video video = importingVideo();
        video.setStatus(VideoStatus.SUCCESS.getCode());
        when(videoMapper.selectById(100L)).thenReturn(video);
        when(chunkMapper.countByVideoId(100L)).thenReturn(3);

        ImportVideoTaskResponse response = videoService.getImportTask(100L, 1L);

        assertEquals(100L, response.getTaskId());
        assertEquals(VideoStatus.SUCCESS.getCode(), response.getStatus());
        assertEquals(3, response.getVideo().getChunkCount());
    }

    @Test
    void submittedImportTaskShouldFinalizeSuccess() {
        Runnable task = submitImportAndCapture();
        Document sourceDocument = sourceDocument();
        Document splitDocument = splitDocument();

        when(subtitleCleaningTransformer.apply(List.of(sourceDocument))).thenReturn(List.of(sourceDocument));
        when(tokenTextSplitter.apply(List.of(sourceDocument))).thenReturn(List.of(splitDocument));
        doNothing().when(dashVectorStore).add(any());

        try (MockedConstruction<BilibiliDocumentReader> ignored = mockConstruction(
                BilibiliDocumentReader.class,
                (mock, context) -> when(mock.get()).thenReturn(List.of(sourceDocument)))) {

            task.run();

            verify(dashVectorStore, times(1)).add(any());
            verify(videoImportTxService, times(1))
                    .finalizeImportSuccess(any(Video.class), eq(1L), any(PreparedVideoImportData.class));
            verify(videoStatusWriter, never()).markFailed(any(Video.class), any());
            verify(subtitleProbeService, never()).probe(any(), any());
        }
    }

    @Test
    void submittedImportTaskShouldMarkFailedWhenCleaningRemovesAllSubtitleSegments() {
        Runnable task = submitImportAndCapture();
        Document sourceDocument = sourceDocument();
        Document cleanedDocument = Document.builder()
                .text("Video Title: 测试标题\nTranscript:")
                .metadata(new HashMap<>())
                .metadata("subtitle_segment_count", 0)
                .build();

        when(subtitleCleaningTransformer.apply(List.of(sourceDocument))).thenReturn(List.of(cleanedDocument));

        try (MockedConstruction<BilibiliDocumentReader> ignored = mockConstruction(
                BilibiliDocumentReader.class,
                (mock, context) -> when(mock.get()).thenReturn(List.of(sourceDocument)))) {

            task.run();

            verify(videoStatusWriter, times(1)).markFailed(
                    any(Video.class),
                    eq("已读取到字幕，但清洗后未保留有效内容，当前视频暂不支持导入。")
            );
            verify(tokenTextSplitter, never()).apply(any());
            verify(dashVectorStore, never()).add(any());
            verify(subtitleProbeService, never()).probe(any(), any());
        }
    }

    @Test
    void submittedImportTaskShouldTellUserToCheckSubtitleButtonWhenProbeFindsNoButton() {
        Runnable task = submitImportAndCapture();
        when(subtitleProbeService.probe(any(), any())).thenReturn(SubtitleProbeResult.noSubtitleButton("no button"));

        try (MockedConstruction<BilibiliDocumentReader> ignored = mockConstruction(
                BilibiliDocumentReader.class,
                (mock, context) -> when(mock.get()).thenReturn(List.of()))) {

            task.run();

            verify(videoStatusWriter, times(1)).markFailed(
                    any(Video.class),
                    eq("未检测到 B 站官方字幕（含 AI 字幕）。请先去视频主页确认播放器右下角是否有“字幕”按钮；若没有，则当前视频暂不支持导入。")
            );
            verify(subtitleCleaningTransformer, never()).apply(any());
            verify(tokenTextSplitter, never()).apply(any());
            verify(dashVectorStore, never()).add(any());
            verify(subtitleProbeService, times(1)).probe(any(), any());
        }
    }

    @Test
    void submittedImportTaskShouldRetryWhenProbeFindsSubtitleButton() {
        Runnable task = submitImportAndCapture();
        when(subtitleProbeService.probe(any(), any())).thenReturn(SubtitleProbeResult.hasSubtitleButton("button found"));
        when(subtitleProbeProperties.getRetryDelaysMillis()).thenReturn(new long[]{0, 0, 0});

        Document sourceDocument = sourceDocument();
        Document splitDocument = splitDocument();
        when(subtitleCleaningTransformer.apply(List.of(sourceDocument))).thenReturn(List.of(sourceDocument));
        when(tokenTextSplitter.apply(List.of(sourceDocument))).thenReturn(List.of(splitDocument));
        doNothing().when(dashVectorStore).add(any());

        AtomicInteger attemptCounter = new AtomicInteger();
        try (MockedConstruction<BilibiliDocumentReader> ignored = mockConstruction(
                BilibiliDocumentReader.class,
                (mock, context) -> {
                    int attempt = attemptCounter.incrementAndGet();
                    if (attempt < 3) {
                        when(mock.get()).thenReturn(List.of());
                    } else {
                        when(mock.get()).thenReturn(List.of(sourceDocument));
                    }
                })) {

            task.run();

            verify(subtitleProbeService, times(1)).probe(any(), any());
            verify(dashVectorStore, times(1)).add(any());
            verify(videoImportTxService, times(1))
                    .finalizeImportSuccess(any(Video.class), eq(1L), any(PreparedVideoImportData.class));
        }
    }

    @Test
    void submittedImportTaskShouldMarkFailedWhenVectorWriteFails() {
        Runnable task = submitImportAndCapture();
        Document sourceDocument = sourceDocument();
        Document splitDocument = splitDocument();

        when(subtitleCleaningTransformer.apply(List.of(sourceDocument))).thenReturn(List.of(sourceDocument));
        when(tokenTextSplitter.apply(List.of(sourceDocument))).thenReturn(List.of(splitDocument));
        doThrow(new RuntimeException("DashVector 写入失败")).when(dashVectorStore).add(any());

        try (MockedConstruction<BilibiliDocumentReader> ignored = mockConstruction(
                BilibiliDocumentReader.class,
                (mock, context) -> when(mock.get()).thenReturn(List.of(sourceDocument)))) {

            task.run();

            verify(videoStatusWriter, times(1)).markFailed(any(Video.class), eq("DashVector 写入失败"));
            verify(dashVectorStore, never()).delete(org.mockito.ArgumentMatchers.<java.util.List<String>>any());
            verify(videoImportTxService, never()).finalizeImportSuccess(any(Video.class), any(), any());
        }
    }

    @Test
    void submittedImportTaskShouldDeleteVectorsWhenFinalizeFailsAfterVectorWrite() {
        Runnable task = submitImportAndCapture();
        Document sourceDocument = sourceDocument();
        Document splitDocument = splitDocument();

        when(subtitleCleaningTransformer.apply(List.of(sourceDocument))).thenReturn(List.of(sourceDocument));
        when(tokenTextSplitter.apply(List.of(sourceDocument))).thenReturn(List.of(splitDocument));
        doNothing().when(dashVectorStore).add(any());
        doThrow(new RuntimeException("finalize failed"))
                .when(videoImportTxService)
                .finalizeImportSuccess(any(Video.class), eq(1L), any(PreparedVideoImportData.class));

        try (MockedConstruction<BilibiliDocumentReader> ignored = mockConstruction(
                BilibiliDocumentReader.class,
                (mock, context) -> when(mock.get()).thenReturn(List.of(sourceDocument)))) {

            task.run();

            verify(dashVectorStore, times(1)).delete(org.mockito.ArgumentMatchers.<java.util.List<String>>any());
            verify(videoStatusWriter, times(1)).markFailed(any(Video.class), eq("finalize failed"));
        }
    }

    @Test
    void deleteVideoShouldDeleteVectorsAfterDatabaseDelete() {
        List<String> vectorIds = List.of("1_BV1KMwgeKECx_0", "1_BV1KMwgeKECx_1");
        when(videoDeleteTxService.deleteVideoData(100L, 1L)).thenReturn(vectorIds);

        videoService.deleteVideo(100L, 1L);

        InOrder inOrder = inOrder(videoDeleteTxService, dashVectorStore);
        inOrder.verify(videoDeleteTxService, times(1)).deleteVideoData(100L, 1L);
        inOrder.verify(dashVectorStore, times(1)).delete(vectorIds);

        verify(videoDeleteTxService, times(1)).deleteVideoData(100L, 1L);
        verify(dashVectorStore, times(1)).delete(vectorIds);
    }

    @Test
    void deleteVideoShouldSkipDashVectorDeleteWhenNoVectorIds() {
        when(videoDeleteTxService.deleteVideoData(100L, 1L)).thenReturn(List.of());

        videoService.deleteVideo(100L, 1L);

        verify(videoDeleteTxService, times(1)).deleteVideoData(100L, 1L);
        verify(dashVectorStore, never()).delete(org.mockito.ArgumentMatchers.<java.util.List<String>>any());
    }

    @Test
    void deleteVideoShouldNotFailUserWhenVectorDeleteFailsAfterDatabaseDelete() {
        List<String> vectorIds = List.of("1_BV1KMwgeKECx_0");
        when(videoDeleteTxService.deleteVideoData(100L, 1L)).thenReturn(vectorIds);
        doThrow(new RuntimeException("DashVector 删除失败")).when(dashVectorStore).delete(vectorIds);

        videoService.deleteVideo(100L, 1L);

        verify(videoDeleteTxService, times(1)).deleteVideoData(100L, 1L);
        verify(dashVectorStore, times(1)).delete(vectorIds);
    }

    private Runnable submitImportAndCapture() {
        when(redisImportLockService.tryLock(eq(1L), eq("BV1KMwgeKECx"), any()))
                .thenReturn(true);
        when(videoImportTxService.createImportingVideo(eq("BV1KMwgeKECx"), eq(1L)))
                .thenReturn(importingVideo());

        videoService.importVideo(buildRequest(), 1L);

        ArgumentCaptor<Runnable> taskCaptor = ArgumentCaptor.forClass(Runnable.class);
        verify(videoImportTaskExecutor).execute(taskCaptor.capture());
        return taskCaptor.getValue();
    }

    private ImportVideoRequest buildRequest() {
        ImportVideoRequest request = new ImportVideoRequest();
        request.setBvidOrUrl("BV1KMwgeKECx");
        request.setSessdata("sessdata");
        request.setBiliJct("biliJct");
        request.setBuvid3("buvid3");
        return request;
    }

    private Document sourceDocument() {
        return Document.builder()
                .text("视频原文")
                .metadata(new HashMap<>())
                .metadata("title", "测试标题")
                .metadata("description", "测试描述")
                .build();
    }

    private Document splitDocument() {
        return Document.builder()
                .text("切分片段")
                .metadata(new HashMap<>())
                .build();
    }

    private Video importingVideo() {
        Video video = new Video();
        video.setId(100L);
        video.setUserId(1L);
        video.setBvid("BV1KMwgeKECx");
        video.setTitle("导入任务 BV1KMwgeKECx");
        video.setDescription(null);
        video.setImportTime(LocalDateTime.now());
        video.setStatus(VideoStatus.IMPORTING.getCode());
        return video;
    }
}
