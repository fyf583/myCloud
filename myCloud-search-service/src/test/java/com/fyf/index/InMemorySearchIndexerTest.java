package com.fyf.index;

import com.fyf.event.SearchEvent;
import com.fyf.event.SearchOp;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 内存索引器单测：新事件在前、按 index 计数、非法事件拒绝、limit 上限。
 */
class InMemorySearchIndexerTest {

    private static SearchEvent event(String index, SearchOp op, long id) {
        return SearchEvent.builder().index(index).op(op).id(id).payload(Map.of("content", "c" + id)).build();
    }

    @Test
    void newestEventComesFirstAndCountsByIndex() {
        InMemorySearchIndexer indexer = new InMemorySearchIndexer();

        indexer.apply(event("note", SearchOp.UPSERT, 1L));
        indexer.apply(event("note", SearchOp.DELETE, 2L));
        indexer.apply(event("diary", SearchOp.UPSERT, 3L));

        List<SearchEvent> recent = indexer.recent(10);
        assertThat(recent).hasSize(3);
        assertThat(recent.get(0).getIndex()).isEqualTo("diary");
        assertThat(recent.get(2).getId()).isEqualTo(1L);

        assertThat(indexer.stats()).containsEntry("note", 2).containsEntry("diary", 1);
    }

    @Test
    void limitIsRespectedAndCapped() {
        InMemorySearchIndexer indexer = new InMemorySearchIndexer();
        for (long i = 1; i <= 30; i++) {
            indexer.apply(event("note", SearchOp.UPSERT, i));
        }

        assertThat(indexer.recent(5)).hasSize(5);
        assertThat(indexer.recent(0)).hasSize(20);
    }

    @Test
    void eventWithoutIndexIsRejected() {
        InMemorySearchIndexer indexer = new InMemorySearchIndexer();

        assertThatThrownBy(() -> indexer.apply(SearchEvent.builder().op(SearchOp.UPSERT).id(1L).build()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
