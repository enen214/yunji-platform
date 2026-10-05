package com.sunshine.yunji.content.article.domain;

/** 状态机只表达允许迁移；审核权限和版本一致性由用例层校验。 */
public final class ArticleLifecycle {
    private ArticleLifecycle() {}
    public static ArticleStatus submit(ArticleStatus current) {
        require(current == ArticleStatus.DRAFT || current == ArticleStatus.REJECTED, "只有草稿或退回内容可提交");
        return ArticleStatus.PENDING_REVIEW;
    }
    public static ArticleStatus publish(ArticleStatus current, boolean approved, boolean exactVersion) {
        require(current == ArticleStatus.PENDING_REVIEW && approved && exactVersion, "发布需要对当前版本审核通过");
        return ArticleStatus.PUBLISHED;
    }
    public static ArticleStatus reject(ArticleStatus current) {
        require(current == ArticleStatus.PENDING_REVIEW, "只有待审内容可退回");
        return ArticleStatus.REJECTED;
    }
    public static ArticleStatus offline(ArticleStatus current) {
        require(current == ArticleStatus.PUBLISHED, "只有已发布内容可下线");
        return ArticleStatus.OFFLINE;
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
