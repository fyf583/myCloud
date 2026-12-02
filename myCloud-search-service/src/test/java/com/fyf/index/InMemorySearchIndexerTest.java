package com.fyf.index;

import com.fyf.dto.SearchPage;
import com.fyf.dto.SearchQuery;
import com.fyf.event.SearchEvent;
import com.fyf.event.SearchOp;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 内存索引器单测：事件记录 + 文档合并 + 查询过滤分页。
 */
class InMemorySearchIndexerTest {

    private static SearchEvent event(String index, SearchOp op, long id) {
        return SearchEvent.builder().index(index).op(op).id(id).payload(Map.of("content", "c" + id)).build();
    }

    private static SearchEvent upsert(String index, long id, Map<String, Object> payload) {
        return SearchEvent.builder().index(index).op(SearchOp.UPSERT).id(id).payload(payload).build();
    }

    private static SearchQuery query(String q, String type, int page, int size) {
        return SearchQuery.builder().q(q).type(type).page(page).size(size).build();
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

    @Test
    void searchHitsByContentAndType() {
        InMemorySearchIndexer indexer = new InMemorySearchIndexer();
        indexer.apply(upsert("note", 1L, Map.of("content", "游标分页用 (create_time, id)")));
        indexer.apply(upsert("diary", 2L, Map.of("content", "今天打通了分页和游标")));
        indexer.apply(upsert("song", 3L, Map.of("title", "START:DASH!!", "content", "μ's")));

        SearchPage all = indexer.search(query("分页", null, 1, 10));
        assertThat(all.getTotal()).isEqualTo(2);
        assertThat(all.getList()).extracting("type").containsExactlyInAnyOrder("note", "diary");

        SearchPage onlyNote = indexer.search(query("分页", "note", 1, 10));
        assertThat(onlyNote.getTotal()).isEqualTo(1);
        assertThat(onlyNote.getList().get(0).getBizId()).isEqualTo(1L);
        assertThat(onlyNote.getList().get(0).getSnippet()).contains("<em>分页</em>");
    }

    @Test
    void searchIgnoresCaseAndSortsByScore() {
        InMemorySearchIndexer indexer = new InMemorySearchIndexer();
        indexer.apply(upsert("note", 1L, Map.of("content", "mybatis 一次")));
        indexer.apply(upsert("note", 2L, Map.of("content", "mybatis mybatis 两次")));

        SearchPage page = indexer.search(query("MyBatis", null, 1, 10));

        assertThat(page.getTotal()).isEqualTo(2);
        assertThat(page.getList().get(0).getBizId()).isEqualTo(2L);
    }

    @Test
    void searchPaginates() {
        InMemorySearchIndexer indexer = new InMemorySearchIndexer();
        for (long i = 1; i <= 25; i++) {
            indexer.apply(upsert("note", i, Map.of("content", "关键词 " + i)));
        }

        SearchPage first = indexer.search(query("关键词", null, 1, 10));
        SearchPage third = indexer.search(query("关键词", null, 3, 10));

        assertThat(first.getTotal()).isEqualTo(25);
        assertThat(first.getList()).hasSize(10);
        assertThat(third.getList()).hasSize(5);
    }

    @Test
    void upsertMergesIntoExistingDocumentAndDeleteRemovesIt() {
        InMemorySearchIndexer indexer = new InMemorySearchIndexer();
        indexer.apply(upsert("note", 1L, Map.of("title", "标题", "content", "正文")));
        // 只改标题的事件不应清空正文
        indexer.apply(upsert("note", 1L, Map.of("title", "新标题")));

        SearchPage hit = indexer.search(query("正文", null, 1, 10));
        assertThat(hit.getTotal()).isEqualTo(1);
        assertThat(hit.getList().get(0).getTitle()).isEqualTo("新标题");

        indexer.apply(SearchEvent.builder().index("note").op(SearchOp.DELETE).id(1L).build());
        assertThat(indexer.search(query("正文", null, 1, 10)).getTotal()).isZero();
    }
}
