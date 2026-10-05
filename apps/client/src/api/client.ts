import type { ApiResponse, ArticlePage, CatalogItem } from '../types/api'

let baseUrl = (import.meta.env.VITE_API_BASE_URL || 'http://127.0.0.1:18088').replace(/\/$/, '')
// #ifdef H5
if (!import.meta.env.VITE_API_BASE_URL) baseUrl = ''
// #endif
let clientId = 'client-web-local'
let accessToken = ''

export const client = {
  setClientId(value: string) { clientId = value },
  setToken(value: string) { accessToken = value },
  async get<T>(path: string, params: Record<string, string | number | undefined> = {}): Promise<ApiResponse<T>> {
    const query = Object.entries(params).filter(([, value]) => value !== undefined)
      .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`).join('&')
    return new Promise((resolve, reject) => {
      uni.request({
        url: `${baseUrl}${path}${query ? `?${query}` : ''}`,
        method: 'GET', header: headers(), timeout: 10000,
        success(response) {
          const body = response.data as ApiResponse<T>
          if (response.statusCode < 200 || response.statusCode >= 300) {
            reject(Object.assign(new Error(body.msg || '请求失败'), { status: response.statusCode, body }))
          } else resolve(body)
        },
        fail: reject
      })
    })
  }
}

function headers(): Record<string, string> {
  return { Accept: 'application/json', clientid: clientId, ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}) }
}

export const catalogApi = {
  categories: () => client.get<CatalogItem[]>('/api/v1/catalog/categories'),
  organizations: () => client.get<CatalogItem[]>('/api/v1/catalog/organizations'),
  keywords: (q = '') => client.get<CatalogItem[]>('/api/v1/catalog/keywords', { q })
}

export const articleApi = {
  page: (params: { pageNum?: number; pageSize?: number; q?: string; categoryId?: string; organizationId?: string }) =>
    client.get<ArticlePage>('/api/v1/articles', params)
}
