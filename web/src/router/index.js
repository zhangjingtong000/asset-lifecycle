import { createRouter, createWebHashHistory } from 'vue-router'
import MainLayout from '../layouts/MainLayout.vue'
import LoginView from '../views/LoginView.vue'
import NoticeList from '../views/NoticeList.vue'
import UserList from '../views/UserList.vue'
import RoleList from '../views/RoleList.vue'
import MenuList from '../views/MenuList.vue'
import DashboardView from '../views/asset/DashboardView.vue'
import AssetInfoCards from '../views/asset/AssetInfoCards.vue'
import AssetBorrowList from '../views/asset/AssetBorrowList.vue'
import AssetRepairList from '../views/asset/AssetRepairList.vue'
import AssetScrapList from '../views/asset/AssetScrapList.vue'
import AssetCheckList from '../views/asset/AssetCheckList.vue'
import AssetReport from '../views/asset/AssetReport.vue'
import LabelView from '../views/asset/LabelView.vue'
import BaseDataView from '../views/asset/BaseDataView.vue'
import OperLogList from '../views/OperLogList.vue'
import BorrowPrintView from '../views/asset/BorrowPrintView.vue'
import LabelBatchView from '../views/asset/LabelBatchView.vue'
import LedgerScreen from '../views/asset/LedgerScreen.vue'

const router = createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/login', component: LoginView },
    { path: '/label/:assetCode', component: LabelView },
    { path: '/label/batch/:ids', component: LabelBatchView },
    { path: '/print/borrow/:id', component: BorrowPrintView },
    { path: '/screen', component: LedgerScreen },
    {
      path: '/',
      component: MainLayout,
      children: [
        { path: '', redirect: '/dashboard' },
        { path: 'dashboard', component: DashboardView },
        { path: 'asset/info', component: AssetInfoCards },
        { path: 'asset/borrow', component: AssetBorrowList },
        { path: 'asset/repair', component: AssetRepairList },
        { path: 'asset/scrap', component: AssetScrapList },
        { path: 'asset/check', component: AssetCheckList },
        { path: 'asset/report', component: AssetReport },
        { path: 'asset/dict', component: BaseDataView },
        { path: 'system/operlog', component: OperLogList },
        { path: 'biz/notice', component: NoticeList },
        { path: 'system/user', component: UserList },
        { path: 'system/role', component: RoleList },
        { path: 'system/menu', component: MenuList },      ]
    }
  ]
})

export default router
