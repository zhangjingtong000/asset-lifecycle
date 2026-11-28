import http from './request'

export const listAssets = params => http.get('/asset/info/list', { params })
export const addAsset = data => http.post('/asset/info', data)
export const updateAsset = data => http.put('/asset/info', data)
export const removeAssets = ids => http.delete(`/asset/info/${ids}`)
export const assetDepreciation = id => http.get(`/asset/info/${id}/depreciation`)
export const depreciationPreview = params => http.get('/asset/info/depreciation/preview', { params })

export const listBorrows = params => http.get('/asset/borrow/list', { params })
export const addBorrow = data => http.post('/asset/borrow', data)
export const returnBorrow = id => http.put(`/asset/borrow/${id}/return`)
export const removeBorrows = ids => http.delete(`/asset/borrow/${ids}`)

export const listRepairs = params => http.get('/asset/repair/list', { params })
export const addRepair = data => http.post('/asset/repair', data)
export const completeRepair = (id, data) =>
  http.put(`/asset/repair/${id}/complete`, typeof data === 'string' ? { result: data } : data)
export const removeRepairs = ids => http.delete(`/asset/repair/${ids}`)

export const listScraps = params => http.get('/asset/scrap/list', { params })
export const addScrap = data => http.post('/asset/scrap', data)
export const approveScrap = id => http.put(`/asset/scrap/${id}/approve`)
export const removeScraps = ids => http.delete(`/asset/scrap/${ids}`)

export const listChecks = params => http.get('/asset/check/list', { params })
export const addCheck = data => http.post('/asset/check', data)
export const updateCheck = data => http.put('/asset/check', data)
export const removeChecks = ids => http.delete(`/asset/check/${ids}`)
export const generateCheckDetails = id => http.post(`/asset/check/${id}/generate`)
export const listCheckDetails = id => http.get(`/asset/check/${id}/details`)
export const recordCheckDetail = data => http.put('/asset/check/detail', data)
export const addCheckSurplus = data => http.post('/asset/check/detail', data)
export const finishCheck = id => http.put(`/asset/check/${id}/finish`)
export const assetCurve = id => http.get(`/asset/info/${id}/depre-curve`)

/* ---- H1 数据字典 ---- */
export const listDict = type => http.get(`/asset/dict/${type}`)
export const addDict = (type, data) => http.post(`/asset/dict/${type}`, data)
export const updateDict = (type, data) => http.put(`/asset/dict/${type}`, data)
export const removeDict = (type, id) => http.delete(`/asset/dict/${type}/${id}`)

/* ---- H2/H3 个人与编辑 ---- */
export const changePassword = data => http.post('/auth/password', data)
export const transferAsset = (id, data) => http.post(`/asset/info/${id}/transfer`, data)
export const assetTimeline = id => http.get(`/asset/info/${id}/timeline`)

/* ---- N3 报修升级 ---- */
export const dispatchRepair = (id, data) => http.post(`/asset/repair/${id}/dispatch`, data)

/* ---- G4 附件 ---- */
export const listAttachments = assetId => http.get(`/asset/attachment/list/${assetId}`)
export const removeAttachment = id => http.delete(`/asset/attachment/${id}`)
/* 附件下载：走 blob（Authorization 头由拦截器带上），不把 token 放进 URL */
export async function downloadAttachment(att) {
  const resp = await http.get(`/asset/attachment/${att.id}/download`, { responseType: 'blob' })
  const url = URL.createObjectURL(resp)
  const a = document.createElement('a')
  a.href = url
  a.download = att.fileName || `attachment-${att.id}`
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}

/* ---- N1 批量导入 ---- */
export const importAssets = formData => http.post('/asset/info/import', formData)

/* ---- N2 增减表 ---- */
export const movementStats = month => http.get('/asset/stats/movement', { params: month ? { month } : {} })

/* ---- G1 操作日志 ---- */
export const listOperLogs = params => http.get('/system/operlog/list', { params })

/* ---- 用户选项（保管人下拉） ---- */
export const listUserOptions = () => http.get('/system/user/list', { params: { page: 1, size: 200 } })

/* ---- 防御性 AI 层：智能查询（LLM 通道可能较慢，单独放宽超时） ---- */
export const aiAsk = question => http.post('/ai/ask', { question }, { timeout: 60000 })
