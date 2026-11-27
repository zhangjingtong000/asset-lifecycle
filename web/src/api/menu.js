import http from './request'

export const listMenus = () => http.get('/system/menu/list')
