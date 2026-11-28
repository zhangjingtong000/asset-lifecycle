<script setup>
import { reactive, ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { login, me } from '../api/auth'
import LedgerMark from '../components/LedgerMark.vue'

const router = useRouter()
const form = reactive({ username: 'admin', password: '' })
const loading = ref(false)

/* 经手人登记：三个岗位，点一行即代入该岗位的账号与口令 */
const persons = [
  { name: '王主任', post: '管理员', note: '审批 · 全量', u: 'admin', p: 'admin123' },
  { name: '张三', post: '资产管理员', note: '入账 · 流转 · 盘点', u: 'zhangsan', p: '123456' },
  { name: '李四', post: '普通员工', note: '查询 · 借用申请', u: 'lisi', p: '123456' }
]

function fill(p) {
  form.username = p.u
  form.password = p.p
}

onMounted(async () => {
  if (sessionStorage.getItem('token')) {
    try {
      await me()
      router.replace('/')
    } catch (e) {
      /* token 失效则留在登录页 */
    }
  }
})

async function submit() {
  if (!form.username || !form.password) return
  loading.value = true
  try {
    const data = await login(form)
    sessionStorage.setItem('token', data.token)
    router.replace('/')
  } catch (e) {
    /* 拦截器已提示 */
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <div class="login-page">
    <!-- 账本页：左侧红色页边线 + 通页账线 -->
    <div class="margin-rule" aria-hidden="true"></div>

    <header class="masthead">
      <LedgerMark :size="52" />
      <div class="mast-text">
        <div class="eyebrow">FIXED ASSET LEDGER</div>
        <h1 class="serif-title sys-name">资产全生命周期管理系统</h1>
      </div>
    </header>
    <div class="mast-rule" aria-hidden="true"></div>

    <!-- 登记条：表单即账目 -->
    <main class="entry">
      <div class="entry-row">
        <span class="entry-label">经手账户</span>
        <el-input v-model="form.username" placeholder="用户名" />
      </div>
      <div class="entry-row">
        <span class="entry-label">口　令</span>
        <el-input
          v-model="form.password"
          type="password"
          placeholder="密码"
          show-password
          @keyup.enter="submit"
        />
      </div>
      <!-- 经手人登记：账本签名行，点一行即代入该岗位的账号与口令 -->
      <div class="sign-block" data-testid="sign-register">
        <div class="sign-head">
          <span class="serif-title">经手人登记</span>
          <span class="demo-badge">演示账号</span>
          <span class="mono">SIGN-IN REGISTER</span>
        </div>
        <button
          v-for="p in persons"
          :key="p.u"
          type="button"
          class="sign-row"
          :data-testid="`sign-${p.u}`"
          @click="fill(p)"
        >
          <span class="sign-name serif">{{ p.name }}</span>
          <span class="sign-post">{{ p.post }}</span>
          <span class="sign-note">{{ p.note }}</span>
          <span class="sign-stamp">代填</span>
        </button>
        <div class="sign-tip">
          演示账号：点击任一经手人，自动代入该岗位的账号与口令。仅为本地演示预置，供生产环境使用前请先改密或删除演示账号。
        </div>
      </div>
      <button class="stamp-btn" :disabled="loading" @click="submit">登 录</button>
      <span v-if="loading" class="loading-hint">核验中…</span>
      <div class="entry-tagline">账实同步 · 责任可溯 · 盘点可信</div>
    </main>

    <!-- 承前页过账行：左右两段之间的账本惯例分隔 -->
    <div class="carry-line" aria-hidden="true">
      <span class="mono">承前页</span>
      <span class="carry-dots"></span>
      <span class="mono">过次页</span>
    </div>

    <!-- 分类账目录（右栏）：账本扉页的科目表，点式引导线 + 页码 -->
    <aside class="catalog" aria-hidden="true">
      <div class="cat-head">
        <span class="serif-title cat-title">分类账目录</span>
        <span class="mono cat-en">CATALOGUE</span>
      </div>
      <div class="cat-row"><span class="cat-name">资产台账</span><span class="cat-dots"></span><span class="mono cat-no">02</span></div>
      <div class="cat-row"><span class="cat-name">借用流转</span><span class="cat-dots"></span><span class="mono cat-no">18</span></div>
      <div class="cat-row"><span class="cat-name">维修记录</span><span class="cat-dots"></span><span class="mono cat-no">26</span></div>
      <div class="cat-row"><span class="cat-name">报废处置</span><span class="cat-dots"></span><span class="mono cat-no">34</span></div>
      <div class="cat-row"><span class="cat-name">资产盘点</span><span class="cat-dots"></span><span class="mono cat-no">41</span></div>
      <div class="cat-row"><span class="cat-name">折旧报表</span><span class="cat-dots"></span><span class="mono cat-no">47</span></div>
    </aside>

    <!-- 经手须知（左下）：账本扉页的使用规约 -->
    <aside class="notice-block" aria-hidden="true">
      <div class="notice-head serif-title">经手须知</div>
      <div class="notice-row"><span class="mono">01</span>账号由管理员统一开通，口令遗失请联系管理员重置</div>
      <div class="notice-row"><span class="mono">02</span>全部操作留痕，成功与失败均可在操作日志追溯</div>
      <div class="notice-row"><span class="mono">03</span>资产状态按状态机流转，报废须经管理岗审批</div>
      <div class="notice-row"><span class="mono">04</span>每台资产附二维码标签，扫码即可查看状态与履历</div>
    </aside>

    <!-- 上一页台账摘录（幽灵账目，右下角，透出上一页） -->
    <aside class="ghost-ledger" aria-hidden="true">
      <div class="ghost-head">
        <span class="mono">…第 47 页</span>
        <span>上一页 · 资产台账</span>
      </div>
      <div class="ghost-row">
        <span class="mono">ZC-2026-101</span>
        <span>办公笔记本-001</span>
        <span class="ghost-status">在用</span>
      </div>
      <div class="ghost-row">
        <span class="mono">ZC-2026-102</span>
        <span>会议平板-002</span>
        <span class="ghost-status">在用</span>
      </div>
      <div class="ghost-row">
        <span class="mono">ZC-2026-103</span>
        <span>网络设备-003</span>
        <span class="ghost-status">在用</span>
      </div>
      <div class="ghost-row">
        <span class="mono">ZC-2026-104</span>
        <span>打印一体机-004</span>
        <span class="ghost-status">在用</span>
      </div>
    </aside>

    <footer class="page-foot">
      <span>内部系统 · 仅限授权人员使用</span>
      <span class="mono">No. 2026-001 · 第 1 页</span>
    </footer>
  </div>
</template>

<style scoped>
.login-page {
  min-height: 100vh;
  background: var(--c-paper);
  background-image: repeating-linear-gradient(
    0deg,
    transparent 0 43px,
    rgba(31, 58, 97, 0.07) 43px 44px
  );
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 52px 0 28px 150px;
}

/* 红色页边线（账本/公文左栏线） */
.margin-rule {
  position: absolute;
  top: 0; bottom: 0;
  left: 118px;
  width: 1.5px;
  background: rgba(181, 67, 52, 0.4);
}

.masthead {
  display: flex;
  align-items: center;
  gap: 16px;
  padding-left: 34px;
}
.sys-name { font-size: 1.7rem; margin: 4px 0 0; }
.mast-rule {
  margin: 22px 40px 0 34px;
  border-top: 3px double rgba(31, 58, 97, 0.45);
}

/* 登记条：标签 + 下划线填写位，无输入框 */
.entry { margin-top: 88px; max-width: 560px; }
.entry-row {
  display: flex;
  align-items: flex-end;
  gap: 14px;
  margin-bottom: 32px;
}
.entry-label {
  font-family: var(--f-display);
  font-size: 1rem;
  color: var(--c-ink);
  white-space: nowrap;
}
.entry-row :deep(.el-input__wrapper) {
  box-shadow: none;
  background: transparent;
  border-radius: 0;
  padding: 0;
}
.entry-row :deep(.el-input__wrapper .el-input__inner) {
  border-bottom: 1.5px solid var(--c-navy);
  border-radius: 0;
  padding: 4px 6px;
  font-family: var(--f-mono);
  height: 32px;
}
.entry-row :deep(.el-input__wrapper.is-focus .el-input__inner) {
  border-bottom-color: var(--c-brass-deep);
}
/* 经手人登记栏：账本签名行（斜体姓名 + 岗位签 + 依据 + 代填印章） */
.sign-block { margin: 4px 0 22px 104px; max-width: 500px; }
.sign-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  border-bottom: 1.5px solid rgba(31, 58, 97, 0.35);
  padding-bottom: 6px;
  margin-bottom: 4px;
}
.sign-head .serif-title { font-size: 0.92rem; letter-spacing: 0.2em; }
.sign-head .mono { font-size: 0.6rem; letter-spacing: 0.16em; color: var(--c-hint); }
.sign-row {
  display: flex;
  align-items: baseline;
  gap: 12px;
  width: 100%;
  padding: 9px 6px 8px;
  background: transparent;
  border: none;
  cursor: pointer;
  border-bottom: 1px dotted rgba(31, 58, 97, 0.28);
  text-align: left;
  transition: background 0.15s;
}
.sign-row:hover { background: rgba(176, 141, 87, 0.09); }
.sign-row:hover .sign-stamp { color: var(--c-red); border-color: var(--c-red); opacity: 1; }
.sign-name {
  font-family: var(--f-display);
  font-size: 1rem;
  color: var(--c-ink);
  letter-spacing: 0.14em;
  font-style: italic;
}
.sign-post {
  font-size: 0.7rem;
  color: #7a6a52;
  background: rgba(176, 141, 87, 0.14);
  border-radius: 999px;
  padding: 1px 9px;
  white-space: nowrap;
}
.sign-note { flex: 1; font-size: 0.7rem; color: var(--c-hint); }
.sign-stamp {
  font-size: 0.62rem;
  color: var(--c-brass-deep);
  border: 1px solid rgba(176, 141, 87, 0.55);
  border-radius: 3px;
  padding: 1px 6px;
  opacity: 0.75;
  transform: rotate(-3deg);
  transition: all 0.15s;
}
.sign-tip {
  margin-top: 8px;
  font-size: 0.66rem;
  color: var(--c-hint);
  letter-spacing: 0.08em;
  line-height: 1.7;
}
/* 演示账号标：登录页明示默认口令是演示预置，不是生产配置 */
.demo-badge {
  font-size: 0.6rem;
  color: var(--c-red);
  border: 1px solid rgba(181, 67, 52, 0.5);
  border-radius: 3px;
  padding: 1px 6px;
  letter-spacing: 0.12em;
  white-space: nowrap;
}

/* 印章式登录按钮 */
.stamp-btn {
  margin-left: 104px;
  font-family: var(--f-display);
  font-size: 1.2rem;
  letter-spacing: 0.4em;
  color: var(--c-red);
  background: transparent;
  border: 2.5px solid var(--c-red);
  border-radius: 8px;
  padding: 10px 38px 10px 44px;
  cursor: pointer;
  transform: rotate(-2deg);
  transition: all 0.15s ease;
}
.stamp-btn:hover:not(:disabled) {
  background: var(--c-red);
  color: #fff;
  transform: rotate(0deg) scale(1.03);
}
.stamp-btn:disabled { opacity: 0.45; cursor: wait; }
.loading-hint { color: var(--c-hint); font-size: 0.75rem; margin-left: 16px; }
.entry-tagline {
  margin: 22px 0 0 104px;
  font-size: 0.72rem;
  color: var(--c-hint);
  letter-spacing: 0.28em;
}

/* 承前页/过次页：上下两段之间的过账分隔行 */
.carry-line {
  position: absolute;
  left: 150px;
  right: 56px;
  top: 730px;
  display: flex;
  align-items: baseline;
  gap: 12px;
  opacity: 0.55;
}
.carry-line .mono { font-size: 0.66rem; color: var(--c-hint); letter-spacing: 0.14em; }
.carry-dots { flex: 1; border-bottom: 1.5px dotted rgba(31, 58, 97, 0.3); transform: translateY(-4px); }

.page-foot {
  margin-top: auto;
  display: flex;
  justify-content: space-between;
  padding: 14px 40px 0 34px;
  color: var(--c-hint);
  font-size: 0.7rem;
}

/* 分类账目录：右栏科目表（账本扉页语言） */
.catalog {
  position: absolute;
  right: 56px;
  top: 250px;
  width: 400px;
  opacity: 0.92;
}
.cat-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  border-bottom: 3px double rgba(31, 58, 97, 0.45);
  padding-bottom: 10px;
  margin-bottom: 12px;
}
.cat-title { font-size: 1.05rem; }
.cat-en { font-size: 0.62rem; letter-spacing: 0.18em; color: var(--c-hint); }
.cat-row { display: flex; align-items: baseline; gap: 10px; padding: 13px 2px; }
.cat-name {
  font-family: var(--f-display);
  font-size: 0.95rem;
  color: var(--c-ink);
  letter-spacing: 0.14em;
}
.cat-dots {
  flex: 1;
  border-bottom: 1.5px dotted rgba(31, 58, 97, 0.4);
  transform: translateY(-4px);
}
.cat-no { font-size: 0.78rem; color: var(--c-brass-deep); }
.cat-note {
  margin-top: 16px;
  font-size: 0.72rem;
  color: var(--c-hint);
  letter-spacing: 0.28em;
  text-align: right;
}

/* 经手须知：左下角使用规约 */
.notice-block {
  position: absolute;
  left: 150px;
  bottom: 54px;
  width: 430px;
  opacity: 0.85;
}
.notice-head {
  font-size: 0.92rem;
  color: var(--c-ink);
  border-bottom: 1.5px solid rgba(31, 58, 97, 0.35);
  padding-bottom: 7px;
  margin-bottom: 9px;
  letter-spacing: 0.2em;
}
.notice-row {
  display: flex;
  align-items: baseline;
  gap: 10px;
  padding: 4px 0;
  font-size: 0.72rem;
  color: var(--c-text);
}
.notice-row .mono { color: var(--c-brass-deep); font-size: 0.68rem; }

/* 上一页台账摘录：右下角幽灵账目 */
.ghost-ledger {
  position: absolute;
  right: 56px;
  bottom: 54px;
  width: 400px;
  opacity: 0.5;
  color: var(--c-text);
}
.ghost-head {
  display: flex;
  justify-content: space-between;
  font-size: 0.68rem;
  color: var(--c-hint);
  letter-spacing: 0.1em;
  margin-bottom: 6px;
}
.ghost-row {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 9px 4px;
  border-bottom: 1px solid rgba(31, 58, 97, 0.12);
  font-size: 0.78rem;
}
.ghost-row .mono { color: var(--c-brass-deep); }
.ghost-row span:nth-child(2) { flex: 1; }
.ghost-status { color: var(--c-green); }

@media (max-width: 1100px) {
  .ghost-ledger, .catalog, .carry-line { display: none; }
  .login-page { padding-left: 110px; }
  .margin-rule { left: 84px; }
}
</style>
