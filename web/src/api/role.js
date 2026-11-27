import http from './request'

export const listRoles = () => http.get('/system/role/list')
export const addRole = data => http.post('/system/role', data)
export const updateRole = data => http.put('/system/role', data)
export const removeRoles = ids => http.delete(`/system/role/${ids}`)
