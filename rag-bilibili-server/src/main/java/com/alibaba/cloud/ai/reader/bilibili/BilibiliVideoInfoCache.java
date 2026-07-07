package com.alibaba.cloud.ai.reader.bilibili;

import java.util.Optional;

public interface BilibiliVideoInfoCache {
    Optional<BilibiliVideoInfo> get(String bvid);

    void put(String bvid, BilibiliVideoInfo videoInfo);
}
