package com.specialweek.work.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.specialweek.storage.OssStorageService;
import com.specialweek.storage.WorkMedia;
import com.specialweek.work.domain.Work;
import com.specialweek.work.mapper.WorkMapper;
import com.specialweek.work.service.impl.WorkServiceImpl;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkListMediaTest {
    @Test
    void automaticFrameUsesExistingCoverConfirmation() {
        String source = WorkMedia.VIDEO_FRAME.temporaryKey(2, ".jpg");
        String key = WorkMedia.COVER.formalKey(2, 8, source);
        assertTrue(key.startsWith("works/8/cover.frame-"));
        assertEquals(key, WorkMedia.COVER.formalKey(2, 8, key));
        assertThrows(IllegalArgumentException.class, () -> WorkMedia.COVER.formalKey(3, 8, source));
    }

    @Test
    void listMediaUsesOneBatchAndHidesInternalVideoKey() {
        WorkMapper mapper = mock(WorkMapper.class);
        OssStorageService storage = mock(OssStorageService.class);
        WorkServiceImpl service = new WorkServiceImpl();
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "storage", storage);
        Work video = new Work().setId(1L);
        Work text = new Work().setId(2L);
        Work media = new Work().setId(1L).setVideoObjectKey("video.mp4");
        when(mapper.selectListMedia(anyList())).thenReturn(List.of(
                new Work().setId(2L).setImages("photo.jpg"), media));
        when(storage.videoPlaybackUrl("video.mp4")).thenReturn("signed-url");
        service.fillListMedia(List.of(video, text));
        assertEquals("signed-url", video.getVideoUrl());
        assertEquals("photo.jpg", text.getImages());
        assertFalse(new ObjectMapper().valueToTree(media).has("videoObjectKey"));
        verify(mapper).selectListMedia(argThat(ids -> ids.size() == 2 && ids.containsAll(List.of(1L, 2L))));
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void listQueriesJoinVideoOnlyForMissingCovers() throws Exception {
        String resource = "mapper/WorkMapper.xml";
        Configuration config = new Configuration();
        try (var xml = getClass().getClassLoader().getResourceAsStream(resource)) {
            new XMLMapperBuilder(xml, config, resource, config.getSqlFragments()).parse();
        }
        var args = Map.of("ids", List.of(1L), "workIds", List.of(1L));
        for (String name : List.of("selectListMedia", "selectFeedOfFollow", "selectHotFeed", "selectFeedByIds")) {
            String sql = config.getMappedStatement(WorkMapper.class.getName() + "." + name).getBoundSql(args).getSql();
            assertTrue(sql.contains("v.video_object_key AS videoObjectKey"), name);
            assertTrue(sql.contains("b.cover_url IS NULL OR b.cover_url = ''"), name);
        }
    }
}
