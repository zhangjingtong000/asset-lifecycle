import http from './request'

export const listUsers = params => http.get('/system/user/list', { params })
export const addUser = data => http.post('/system/user', data)
export const updateUser = data => http.put('/system/user', data)
export const removeUsers = ids => http.delete(`/system/user/${ids}`)
export const resetPwd = (id, password) => http.put(`/system/user/${id}/password`, { password })
