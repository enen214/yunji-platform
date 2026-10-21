export interface ApiResponse<T> { code: number; msg: string; data: T }
export interface CatalogItem { id: string; parentId: string | null; name: string; type: string; sortOrder: number }
export interface ArticleCard { id: string; title: string; summary: string | null; coverUrl: string | null; contentType: string; sourceName: string | null; publishedAt: string | null; effectiveTo: string | null; score: number; effectiveFrom: string|null; carrierType: 'TEXT_IMAGE'|'LONG_IMAGE'|'FILE'; abnormal:boolean; lifecycleState:'UPCOMING'|'ACTIVE'|'EXPIRED' }
export interface ArticlePage { items: ArticleCard[]; total: number; pageNum: number; pageSize: number; snapshotAt:string;nextCursor:string|null }
export interface ArticleDetail {article:ArticleCard;richText:string;sourceUrl:string|null;versionId:string;interpretation:string|null;originalText:string|null;labels:{id:string;name:string}[];keywords:{id:string;name:string}[]}
