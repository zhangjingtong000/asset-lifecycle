import http from './request'

export const listNotice = params => http.get('/biz/notice/list', { params })
export const addNotice = data => http.post('/biz/notice', data)
export const updateNotice = data => http.put('/biz/notice', data)
export const removeNotice = ids => http.delete(`/biz/notice/${ids}`)
