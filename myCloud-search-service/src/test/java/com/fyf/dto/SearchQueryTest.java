package com.fyf.dto;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 查询参数归一与深分页边界（ES max_result_window = 10000） */
class SearchQueryTest {

    private static SearchQuery query(int page, int size) {
        return SearchQuery.builder().q("x").page(page).size(size).build();
    }

    @Test
    void pageAndSizeAreNormalized() {
        assertThat(query(0, 0).normalizedPage()).isEqualTo(1);
        assertThat(query(-5, -1).normalizedPage()).isEqualTo(1);
        assertThat(query(3, 0).normalizedSize()).isEqualTo(10);
        assertThat(query(3, 50).normalizedSize()).isEqualTo(20);
        assertThat(query(3, 5).normalizedSize()).isEqualTo(5);
    }

    @Test
    void offsetIsCalculatedFromNormalizedValues() {
        assertThat(query(1, 10).offset()).isZero();
        assertThat(query(2, 10).offset()).isEqualTo(10);
        // page=0 归一为 1，size 超上限归一为 20
        assertThat(query(0, 999).offset()).isZero();
    }

    @Test
    void deepPagingIsRejectedAtTheBoundary() {
        // from=9990 + size=10 = 10000，正好等于上限，允许
        assertThat(query(1000, 10).isTooDeep()).isFalse();
        // from=10000 + size=10 = 10010 > 10000，拒绝
        assertThat(query(1001, 10).isTooDeep()).isTrue();
        assertThat(query(100000, 20).isTooDeep()).isTrue();
    }
}