package com.fyf.index;

import com.fyf.event.SearchEvent;
import com.fyf.event.SearchOp;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * ES 索引器单测：不需要真实 Elasticsearch，全部用 Mockito 校验交互。
 */
class ElasticsearchIndexerTest {

    private final ElasticsearchOperations operations = mock(ElasticsearchOperations.class);
    private final ElasticsearchIndexer indexer = new ElasticsearchIndexer(operations);

    private static SearchEvent upsert(String index, long id, Map<String, Object> payload, long occurredAt) {
        return SearchEvent.builder().index(index).op(SearchOp.UPSERT).id(id)
                .payload(payload).occurredAt(occurredAt).build();
    }

    @Test
    void upsertCreatesDocumentWhenAbsent() {
        indexer.apply(upsert("note", 1L, Map.of("content", "游标分页"), 100L));

        ArgumentCaptor<SearchDocument> captor = ArgumentCaptor.forClass(SearchDocument.class);
        verify(operations).save(captor.capture());
        SearchDocument saved = captor.getValue();
        assertThat(saved.getId()).isEqualTo("note:1");
        assertThat(saved.getType()).isEqualTo("note");
        assertThat(saved.getBizId()).isEqualTo(1L);
        assertThat(saved.getContent()).isEqualTo("游标分页");
        assertThat(saved.getOccurredAt()).isEqualTo(100L);
    }

    @Test
    void upsertMergesIntoExistingDocumentSoUnchangedFieldsSurvive() {
        SearchDocument existing = SearchDocument.builder().id("note:1").type("note").bizId(1L)
                .title("旧标题").content("旧内容").occurredAt(1L).build();
        when(operations.get("note:1", SearchDocument.class)).thenReturn(existing);

        indexer.apply(upsert("note", 1L, Map.of("content", "新内容"), 2L));

        ArgumentCaptor<SearchDocument> captor = ArgumentCaptor.forClass(SearchDocument.class);
        verify(operations).save(captor.capture());
        assertThat(captor.getValue().getContent()).isEqualTo("新内容");
        // 事件里没带 title，合并后必须保留旧值
        assertThat(captor.getValue().getTitle()).isEqualTo("旧标题");
        assertThat(captor.getValue().getOccurredAt()).isEqualTo(2L);
    }

    @Test
    void deleteRemovesExistingDocument() {
        when(operations.exists("diary:3", SearchDocument.class)).thenReturn(true);

        indexer.apply(SearchEvent.builder().index("diary").op(SearchOp.DELETE).id(3L).build());

        verify(operations).delete("diary:3", SearchDocument.class);
    }

    @Test
    void deleteIgnoresMissingDocument() {
        when(operations.exists("diary:3", SearchDocument.class)).thenReturn(false);

        indexer.apply(SearchEvent.builder().index("diary").op(SearchOp.DELETE).id(3L).build());

        verify(operations, never()).delete(anyString(), eq(SearchDocument.class));
    }

    @Test
    void invalidEventIsRejected() {
        assertThatThrownBy(() -> indexer.apply(SearchEvent.builder().op(SearchOp.UPSERT).id(1L).build()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void writeFailureIsPropagatedSoMessageGoesToDlq() {
        when(operations.save(any(SearchDocument.class))).thenThrow(new RuntimeException("es down"));

        assertThatThrownBy(() -> indexer.apply(upsert("note", 1L, Map.of("content", "c"), 1L)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("note:1");
    }

    @Test
    void statsCountOnlySuccessfulEvents() {
        indexer.apply(upsert("note", 1L, Map.of("content", "a"), 1L));
        when(operations.save(any(SearchDocument.class))).thenThrow(new RuntimeException("es down"));
        assertThatThrownBy(() -> indexer.apply(upsert("note", 2L, Map.of("content", "b"), 2L)));

        assertThat(indexer.stats()).containsEntry("note", 1);
        assertThat(indexer.recent(10)).hasSize(1);
    }
}