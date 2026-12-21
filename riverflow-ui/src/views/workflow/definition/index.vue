<template>
  <div class="rf-list-page">
    <div class="fd-layout">
      <!-- 左侧流程目录（可折叠） -->
      <aside v-if="!catalogCollapsed" class="fd-catalog">
        <div class="catalog-header">
          <span class="catalog-title">流程目录</span>
          <span class="catalog-header-ops">
            <el-tooltip content="新建目录" placement="top">
              <button class="catalog-add-btn" @click="handleAddApp">
                <el-icon :size="14"><Plus /></el-icon>
              </button>
            </el-tooltip>
            <el-tooltip content="收起目录" placement="top">
              <button class="catalog-add-btn" @click="toggleCatalog(true)">
                <el-icon :size="14"><Fold /></el-icon>
              </button>
            </el-tooltip>
          </span>
        </div>
        <div class="catalog-list">
          <div
            class="catalog-item"
            :class="{ active: selectedAppCode === '' }"
            @click="selectCatalog('')"
          >
            <el-icon class="catalog-icon"><Grid /></el-icon>
            <span class="catalog-name">全部流程</span>
            <span class="catalog-count">{{ catalogTotalCount }}</span>
          </div>
          <div
            v-for="app in appList"
            :key="app.id"
            class="catalog-item"
            :class="{ active: selectedAppCode === app.appCode }"
            @click="selectCatalog(app.appCode)"
          >
            <el-icon class="catalog-icon"><Folder /></el-icon>
            <span class="catalog-name" :title="app.appName">{{ app.appName }}</span>
            <span class="catalog-count">{{ app.flowCount || 0 }}</span>
            <span class="catalog-ops" @click.stop>
              <el-icon title="重命名" @click="handleEditApp(app)"><Edit /></el-icon>
              <el-icon title="删除目录" @click="handleDeleteApp(app)"><Delete /></el-icon>
            </span>
          </div>
          <div
            class="catalog-item ungrouped"
            :class="{ active: selectedAppCode === UNGROUPED }"
            @click="selectCatalog(UNGROUPED)"
          >
            <el-icon class="catalog-icon"><FolderOpened /></el-icon>
            <span class="catalog-name">未分组</span>
            <span class="catalog-count">{{ ungroupedCount }}</span>
          </div>
        </div>
      </aside>

      <!-- 目录收起后的展开条 -->
      <div v-else class="fd-catalog-collapsed" @click="toggleCatalog(false)">
        <el-tooltip content="展开目录" placement="right">
          <el-icon><Expand /></el-icon>
        </el-tooltip>
        <span class="collapsed-label">流程目录</span>
      </div>

      <!-- 右侧主内容 -->
      <div class="fd-main">
    <!-- 页面头部 -->
    <div class="rf-list-header">
      <div>
        <h1 class="title">流程定义</h1>
        <p class="subtitle">管理和配置业务流程模板，支持拖拽编排与可视化设计</p>
      </div>
      <button class="btn-primary" @click="handleCreate">
        <el-icon :size="16"><Plus /></el-icon>
        <span>新建流程</span>
      </button>
    </div>

    <!-- 搜索筛选栏 -->
    <div class="rf-search-bar">
      <div class="search-fields">
        <el-input
          v-model="searchForm.keyword"
          placeholder="搜索流程名称或编码"
          clearable
          style="width: 260px"
          @keyup.enter="handleSearch"
        >
          <template #prefix>
            <el-icon><Search /></el-icon>
          </template>
        </el-input>
        <el-select v-model="searchForm.status" placeholder="全部状态" clearable style="width: 140px" @change="handleSearch">
          <el-option label="已发布" :value="1" />
          <el-option label="草稿" :value="0" />
          <el-option label="已下线" :value="2" />
        </el-select>
        <el-select v-model="searchForm.triggerType" placeholder="全部触发方式" clearable style="width: 150px" @change="handleSearch">
          <el-option label="手动" value="manual" />
          <el-option label="定时" value="cron" />
          <el-option label="事件" value="event" />
        </el-select>
        <el-select v-model="searchForm.executionMode" placeholder="全部模式" clearable style="width: 130px" @change="handleSearch">
          <el-option label="异步" value="ASYNC" />
          <el-option label="同步" value="SYNC" />
        </el-select>
        <el-checkbox v-model="searchForm.showAllVersions" @change="handleSearch" style="margin-left: 8px">
          显示所有版本
        </el-checkbox>
      </div>
      <div class="search-actions">
        <button class="btn-search" @click="handleSearch">
          <el-icon><Search /></el-icon>
          <span>查询</span>
        </button>
        <button class="btn-reset" @click="handleReset">
          <el-icon><RefreshRight /></el-icon>
          <span>重置</span>
        </button>
      </div>
    </div>

    <!-- 数据表格 -->
    <div class="rf-table-card">
      <el-table :data="tableData" v-loading="loading" class="rf-data-table" :fit="false" max-height="480">
        <el-table-column type="index" label="#" width="52" align="center" />

        <el-table-column prop="flowCode" label="流程编码" width="260">
          <template #default="{ row }">
            <span class="rf-code">{{ row.flowCode }}</span>
          </template>
        </el-table-column>

        <el-table-column prop="flowName" label="流程名称" min-width="200" show-overflow-tooltip />

        <el-table-column prop="itemCode" label="绑定事项" width="150">
          <template #default="{ row }">
            <span class="rf-mono" style="font-size: 12px; color: var(--rf-text-secondary)">{{ row.itemCode || '-' }}</span>
          </template>
        </el-table-column>

        <el-table-column prop="triggerType" label="触发方式" width="100" align="center">
          <template #default="{ row }">
            <span :class="['rf-tag', row.triggerType || 'manual']">{{ triggerLabel(row.triggerType) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="定时任务" width="110" align="center">
          <template #default="{ row }">
            <el-switch
              v-if="row.triggerType === 'cron' && row.status === 1"
              :model-value="row.cronEnabled === 1"
              :loading="cronSwitchLoading === row.id"
              inline-prompt
              active-text="运行"
              inactive-text="停止"
              @change="handleCronToggle(row, $event)"
            />
            <span v-else-if="row.triggerType === 'cron'" class="rf-mono" style="font-size: 12px; color: var(--rf-text-muted)">未发布</span>
            <span v-else class="rf-mono" style="font-size: 12px; color: var(--rf-text-muted)">-</span>
          </template>
        </el-table-column>

        <el-table-column prop="executionMode" label="执行模式" width="100" align="center">
          <template #default="{ row }">
            <span :class="['rf-tag', row.executionMode === 'SYNC' ? 'sync' : 'async']">
              {{ executionModeLabel(row.executionMode) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column prop="version" label="版本" width="80" align="center">
          <template #default="{ row }">
            <span class="rf-mono" style="font-size: 12px; color: var(--rf-text-muted)">v{{ row.version }}</span>
          </template>
        </el-table-column>

        <el-table-column prop="status" label="状态" width="120" align="center">
          <template #default="{ row }">
            <span :class="['rf-status', statusClass(row.status)]">
              <span class="dot"></span>
              {{ statusLabel(row.status) }}
            </span>
          </template>
        </el-table-column>

        <el-table-column prop="createTime" label="创建时间" width="195">
          <template #default="{ row }">
            <span class="rf-time">{{ formatTime(row.createTime) }}</span>
          </template>
        </el-table-column>

        <el-table-column label="操作" width="230" fixed="right" align="center">
          <template #default="{ row }">
            <div class="rf-actions">
              <el-tooltip content="设计" placement="top">
                <button class="action-btn primary" @click="handleDesign(row)">
                  <el-icon><EditPen /></el-icon>
                </button>
              </el-tooltip>
              <el-tooltip v-if="row.status === 0" content="发布" placement="top">
                <button class="action-btn success" @click="handlePublish(row)">
                  <el-icon><Promotion /></el-icon>
                </button>
              </el-tooltip>
              <el-tooltip v-if="row.status === 1" content="下线" placement="top">
                <button class="action-btn warning" @click="handleOffline(row)">
                  <el-icon><Download /></el-icon>
                </button>
              </el-tooltip>
              <el-tooltip v-if="row.status === 1" content="手动执行一次（不影响定时任务开关）" placement="top">
                <button class="action-btn success" @click="handleRunOnce(row)">
                  <el-icon><CaretRight /></el-icon>
                </button>
              </el-tooltip>
              <el-tooltip content="编辑" placement="top">
                <button class="action-btn" @click="handleEdit(row)">
                  <el-icon><Edit /></el-icon>
                </button>
              </el-tooltip>
              <el-dropdown trigger="click" placement="bottom-end" popper-class="rf-action-dropdown">
                <button class="action-btn" @click.stop>
                  <el-icon><MoreFilled /></el-icon>
                </button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item @click="handleCopyVersion(row)">
                      <el-icon><CopyDocument /></el-icon>创建新版本
                    </el-dropdown-item>
                    <el-dropdown-item @click="handleDuplicate(row)">
                      <el-icon><Files /></el-icon>复制为新流程
                    </el-dropdown-item>
                    <el-dropdown-item v-if="row.status === 1 && row.executionMode === 'SYNC'" @click="handleSyncDebug(row)">
                      <el-icon><VideoPlay /></el-icon>同步调试
                    </el-dropdown-item>
                    <el-dropdown-item @click="handleViewVersions(row)">
                      <el-icon><Clock /></el-icon>历史版本
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
              <el-tooltip content="删除" placement="top">
                <button class="action-btn danger" @click="handleDelete(row)">
                  <el-icon><Delete /></el-icon>
                </button>
              </el-tooltip>
            </div>
          </template>
        </el-table-column>

        <!-- 空状态插槽：替换表格默认的暂无数据 -->
        <template #empty>
          <div class="rf-empty">
            <svg width="64" height="64" viewBox="0 0 24 24" fill="none" stroke="#cbd5e1" stroke-width="1.2" style="margin-bottom: 16px">
              <rect x="3" y="3" width="18" height="18" rx="2" />
              <path d="M3 9h18" />
              <path d="M9 21V9" />
            </svg>
            <div class="empty-title">暂无流程定义</div>
            <div class="empty-desc">点击右上角「新建流程」创建第一个业务流程</div>
          </div>
        </template>
      </el-table>

      <!-- 分页 -->
      <div class="rf-pagination">
        <el-pagination
          v-model:current-page="pagination.page"
          v-model:page-size="pagination.size"
          :total="pagination.total"
          :page-sizes="[10, 20, 50]"
          layout="total, sizes, prev, pager, next, jumper"
          @update:page-size="handleSearch"
          @update:current-page="handleSearch"
        />
      </div>
    </div>
      </div>
    </div>

    <!-- 目录新建/编辑弹窗 -->
    <el-dialog v-model="appDialogVisible" :title="appForm.id ? '编辑目录' : '新建目录'" width="480px" destroy-on-close>
      <el-form :model="appForm" label-width="90px">
        <el-form-item label="目录编码" required>
          <el-input v-model="appForm.appCode" placeholder="如：gov-affairs（保存后不可修改）" :disabled="!!appForm.id" maxlength="50" />
        </el-form-item>
        <el-form-item label="目录名称" required>
          <el-input v-model="appForm.appName" placeholder="请输入目录名称" maxlength="50" show-word-limit />
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="appForm.description" type="textarea" :rows="2" placeholder="选填" maxlength="200" />
        </el-form-item>
        <el-form-item label="排序号">
          <el-input-number v-model="appForm.sortNo" :min="0" :max="9999" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="appDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="appSaving" @click="confirmApp">保存</el-button>
      </template>
    </el-dialog>

    <!-- 编辑弹窗 -->
    <el-dialog v-model="editVisible" title="编辑流程" width="860px" destroy-on-close class="edit-dialog">
      <el-form :model="editForm" label-width="100px" class="edit-form">
        <el-form-item label="流程编码">
          <el-input v-model="editForm.flowCode" disabled />
        </el-form-item>
        <el-form-item label="流程名称">
          <el-input v-model="editForm.flowName" placeholder="请输入流程名称" maxlength="50" show-word-limit />
        </el-form-item>
        <el-form-item label="绑定事项">
          <el-input v-model="editForm.itemCode" placeholder="请输入事项编码" />
        </el-form-item>
        <el-form-item label="所属目录">
          <el-select v-model="editForm.appCode" placeholder="未分组" clearable style="width: 100%">
            <el-option v-for="app in appList" :key="app.appCode" :label="app.appName" :value="app.appCode" />
          </el-select>
        </el-form-item>
        <el-form-item label="执行模式">
          <el-select v-model="editForm.executionMode" style="width: 100%">
            <el-option label="异步（支持定时/长流程）" value="ASYNC" />
            <el-option label="同步（仅短链路API编排）" value="SYNC" />
          </el-select>
        </el-form-item>
        <el-form-item label="触发方式">
          <el-select v-model="editForm.triggerType" style="width: 100%" @change="handleTriggerTypeChange">
            <el-option label="手动触发" value="manual" />
            <el-option label="定时触发" value="cron" />
            <el-option label="事件触发" value="event" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="editForm.triggerType === 'cron'" label="Cron表达式">
          <el-input
            v-model="editForm.triggerConfig"
            placeholder="6段表达式，如：0 0 2 * * ? （每天凌晨2点）"
            clearable
            @blur="handleCronPreview"
          />
          <div class="cron-preview">
            <el-button link type="primary" size="small" :loading="cronPreviewLoading" @click="handleCronPreview">
              预览执行时间
            </el-button>
            <span v-if="cronPreviewError" class="cron-error">{{ cronPreviewError }}</span>
            <template v-if="cronPreviewTimes.length > 0">
              <span class="cron-tip">最近 {{ cronPreviewTimes.length }} 次执行时间：</span>
              <div v-for="(t, i) in cronPreviewTimes" :key="i" class="cron-time-item">{{ t }}</div>
            </template>
          </div>
        </el-form-item>
        <el-form-item label="流程入参">
          <div class="param-table-wrapper">
            <div class="param-toolbar">
              <el-button type="primary" size="small" @click="addFlowParam">
                <el-icon><Plus /></el-icon> 添加参数
              </el-button>
            </div>
            <el-table :data="flowParams" size="small" border style="width: 100%">
              <el-table-column label="参数键" width="220">
                <template #default="{ row }">
                  <div :class="['param-key-cell', getFlowParamLevel(row) > 0 ? 'has-indent' : '']" :style="{ paddingLeft: (getFlowParamLevel(row) * 28 + 8) + 'px' }">
                    <el-input v-model="row.paramKey" size="small" placeholder="如：params.a0188" />
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="参数名称" width="100">
                <template #default="{ row }">
                  <el-input v-model="row.paramName" size="small" placeholder="名称" />
                </template>
              </el-table-column>
              <el-table-column label="数据类型" width="100">
                <template #default="{ row }">
                  <el-select v-model="row.dataType" size="small" style="width: 100%">
                    <el-option label="string" value="string" />
                    <el-option label="int" value="int" />
                    <el-option label="double" value="double" />
                    <el-option label="boolean" value="boolean" />
                    <el-option label="object" value="object" />
                    <el-option label="array" value="array" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="默认值" min-width="120">
                <template #default="{ row }">
                  <el-input v-model="row.defaultValue" size="small" placeholder="默认值" :disabled="row.dataType === 'object' || row.dataType === 'array'" />
                </template>
              </el-table-column>
              <el-table-column label="操作" width="120" align="center">
                <template #default="{ row, $index }">
                  <el-button v-if="row.dataType === 'object' || row.dataType === 'array'" link type="primary" size="small" @click="addChildFlowParam($index)">+子项</el-button>
                  <el-button link type="danger" size="small" @click="removeFlowParam($index)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
            <div v-if="flowParams.length === 0" class="param-empty">
              暂无参数，点击「添加参数」配置流程默认入参
            </div>
          </div>
        </el-form-item>
        <el-form-item label="流程出参">
          <div class="param-table-wrapper">
            <div class="param-toolbar">
              <el-button type="primary" size="small" @click="addFlowOutputParam">
                <el-icon><Plus /></el-icon> 添加参数
              </el-button>
            </div>
            <el-table :data="flowOutputParams" size="small" border style="width: 100%">
              <el-table-column label="参数键" width="220">
                <template #default="{ row }">
                  <div :class="['param-key-cell', getFlowOutputParamLevel(row) > 0 ? 'has-indent' : '']" :style="{ paddingLeft: (getFlowOutputParamLevel(row) * 28 + 8) + 'px' }">
                    <el-input v-model="row.paramKey" size="small" placeholder="如：result.code" />
                  </div>
                </template>
              </el-table-column>
              <el-table-column label="参数名称" width="100">
                <template #default="{ row }">
                  <el-input v-model="row.paramName" size="small" placeholder="名称" />
                </template>
              </el-table-column>
              <el-table-column label="数据类型" width="100">
                <template #default="{ row }">
                  <el-select v-model="row.dataType" size="small" style="width: 100%">
                    <el-option label="string" value="string" />
                    <el-option label="int" value="int" />
                    <el-option label="double" value="double" />
                    <el-option label="boolean" value="boolean" />
                    <el-option label="object" value="object" />
                    <el-option label="array" value="array" />
                  </el-select>
                </template>
              </el-table-column>
              <el-table-column label="默认值" min-width="120">
                <template #default="{ row }">
                  <el-input v-model="row.defaultValue" size="small" placeholder="默认值" :disabled="row.dataType === 'object' || row.dataType === 'array'" />
                </template>
              </el-table-column>
              <el-table-column label="操作" width="120" align="center">
                <template #default="{ row, $index }">
                  <el-button v-if="row.dataType === 'object' || row.dataType === 'array'" link type="primary" size="small" @click="addChildFlowOutputParam($index)">+子项</el-button>
                  <el-button link type="danger" size="small" @click="removeFlowOutputParam($index)">删除</el-button>
                </template>
              </el-table-column>
            </el-table>
            <div v-if="flowOutputParams.length === 0" class="param-empty">
              暂无参数，点击「添加参数」配置流程输出参数
            </div>
          </div>
        </el-form-item>
        <template v-if="editForm.executionMode === 'SYNC'">
          <el-form-item label="响应脚本">
            <el-select
              v-model="editForm.resultScriptId"
              placeholder="不配置则返回默认 JSON 结构"
              clearable
              filterable
              :loading="scriptOptionsLoading"
              style="width: 100%"
            >
              <el-option
                v-for="s in scriptOptions"
                :key="s.id"
                :label="`${s.scriptName}（${s.scriptCode}）`"
                :value="s.id"
              />
            </el-select>
            <div class="form-item-tip">
              配置后同步接口的响应由脚本渲染并直接写出，脚本可返回 XML 字符串、
              { contentType, body, httpStatus }，或其他业务 Map（整体按 JSON 输出）；
              可用变量：output、status、desc、time、businessKey、params
            </div>
          </el-form-item>
          <el-form-item v-if="editForm.resultScriptId" label="Content-Type">
            <el-input
              v-model="editForm.resultContentType"
              placeholder="application/xml;charset=UTF-8"
              maxlength="100"
            />
            <div class="form-item-tip">
              脚本返回纯字符串时使用的响应 Content-Type；脚本返回 contentType 时以脚本为准
            </div>
          </el-form-item>
        </template>
      </el-form>
      <template #footer>
        <el-button @click="editVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmEdit" :loading="editLoading">保存</el-button>
      </template>
    </el-dialog>

    <!-- 同步调试弹窗 -->
    <el-dialog v-model="syncDebugVisible" title="同步流程调试" width="640px" destroy-on-close :close-on-click-modal="false">
      <el-form ref="syncDebugFormRef" :model="syncDebugForm" label-width="100px">
        <el-form-item label="流程编码">
          <el-input v-model="syncDebugForm.flowCode" disabled />
        </el-form-item>
        <el-form-item label="流程名称">
          <el-input v-model="syncDebugForm.flowName" disabled />
        </el-form-item>
        <el-form-item label="业务主键">
          <el-input v-model="syncDebugForm.businessKey" placeholder="可选，如办件流水号" />
        </el-form-item>
        <el-form-item label="超时(ms)">
          <el-input-number v-model="syncDebugForm.timeoutMs" :min="1000" :max="120000" :step="1000" style="width: 160px" />
          <span style="margin-left: 8px; color: var(--rf-text-muted); font-size: 12px">默认 30000ms，最大 120000ms</span>
        </el-form-item>
        <el-form-item label="请求格式">
          <el-radio-group v-model="syncDebugForm.contentType">
            <el-radio value="application/json">application/json</el-radio>
            <el-radio value="application/x-www-form-urlencoded">application/x-www-form-urlencoded</el-radio>
          </el-radio-group>
        </el-form-item>

        <!-- JSON 模式：大文本框 -->
        <el-form-item v-if="syncDebugForm.contentType === 'application/json'" label="上下文变量">
          <el-input
            v-model="syncDebugForm.variablesJson"
            type="textarea"
            :rows="6"
            placeholder="请输入 JSON 对象，例如：&#10;{&#10;  &quot;xmlStr&quot;: &quot;<?xml version=\&quot;1.0\&quot;?>...&quot;&#10;}"
          />
        </el-form-item>

        <!-- 表单模式：键值对列表 -->
        <el-form-item v-else label="表单参数">
          <div class="form-params-list">
            <div
              v-for="(param, idx) in syncDebugForm.formParams"
              :key="idx"
              class="form-param-row"
              style="display:flex; gap:8px; align-items:center; flex-wrap:nowrap;"
            >
              <el-input
                v-model="param.key"
                placeholder="参数名，如 xmlStr"
                style="width:160px; flex-shrink:0;"
                clearable
              />
              <el-input
                v-model="param.value"
                placeholder="参数值"
                style="flex:1; min-width:0;"
              />
              <el-tooltip content="删除" placement="top">
                <el-button
                  link
                  type="danger"
                  size="small"
                  style="flex-shrink:0;"
                  @click="removeFormParam(idx)"
                >
                  <el-icon><Delete /></el-icon>
                </el-button>
              </el-tooltip>
            </div>
            <el-button link type="primary" :icon="Plus" size="small" @click="addFormParam">
              添加参数
            </el-button>
          </div>
        </el-form-item>
      </el-form>

      <!-- 执行结果 -->
      <div v-if="syncDebugResult !== null" class="sync-result">
        <div class="sync-result-header">
          <span class="sync-result-title">执行结果</span>
          <el-tag v-if="syncDebugSuccess" type="success" size="small">成功</el-tag>
          <el-tag v-else type="danger" size="small">失败</el-tag>
        </div>
        <pre class="sync-result-body">{{ JSON.stringify(syncDebugResult, null, 2) }}</pre>
      </div>

      <template #footer>
        <el-button @click="syncDebugVisible = false">关闭</el-button>
        <el-button type="primary" @click="confirmSyncDebug" :loading="syncDebugLoading">执行</el-button>
      </template>
    </el-dialog>

    <!-- 历史版本弹窗 -->
    <el-dialog v-model="versionVisible" :title="`历史版本 - ${versionFlowName}`" width="720px" destroy-on-close>
      <el-table :data="versionData" v-loading="versionLoading" size="small" class="rf-data-table">
        <el-table-column prop="version" label="版本" width="80" align="center">
          <template #default="{ row }">
            <span class="rf-mono">v{{ row.version }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="flowName" label="流程名称" min-width="180" />
        <el-table-column prop="status" label="状态" width="100" align="center">
          <template #default="{ row }">
            <span :class="['rf-status', statusClass(row.status)]">
              <span class="dot"></span>
              {{ statusLabel(row.status) }}
            </span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180">
          <template #default="{ row }">
            <span class="rf-time">{{ formatTime(row.createTime) }}</span>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="handleDesign(row)">设计</el-button>
            <el-button link type="primary" size="small" @click="handleCopyVersion(row)">复制</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>

    <!-- 复制为全新流程弹窗 -->
    <el-dialog v-model="duplicateVisible" title="复制为新流程" width="480px" destroy-on-close>
      <el-form :model="duplicateForm" label-width="90px">
        <el-form-item label="流程名称" required>
          <el-input v-model="duplicateForm.flowName" placeholder="请输入新流程名称" maxlength="50" show-word-limit />
        </el-form-item>
        <el-form-item label="流程编码" required>
          <el-input v-model="duplicateForm.flowCode" placeholder="请输入新流程编码（唯一）" maxlength="100" />
        </el-form-item>
        <el-form-item>
          <span style="color: var(--rf-text-muted); font-size: 12px">
            将复制该流程的节点、连线和全部配置，生成草稿状态的新流程
          </span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="duplicateVisible = false">取消</el-button>
        <el-button type="primary" :loading="duplicateLoading" @click="submitDuplicate">确认复制</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getFlowDefinitionList,
  getFlowDefinitionDetail,
  publishFlowDefinition,
  offlineFlowDefinition,
  deleteFlowDefinition,
  saveFlowDefinition,
  copyFlowDefinition,
  duplicateFlowDefinition,
  getFlowVersions,
  executeSyncFlow,
  previewCronTimes,
  updateCronStatus,
  startFlowInstance,
  getFlowAppList,
  saveFlowApp,
  deleteFlowApp
} from '@/api/workflow'
import { getApiScriptList } from '@/api/apiMgr'

const router = useRouter()
const loading = ref(false)
const editVisible = ref(false)
const editLoading = ref(false)
const editForm = reactive({ id: null, flowCode: '', flowName: '', itemCode: '', appCode: '', executionMode: 'ASYNC', triggerType: 'manual', triggerConfig: '', inputParams: '', outputParams: '', resultScriptId: null, resultContentType: '' })

// 响应脚本候选列表（脚本库中启用的脚本）
const scriptOptions = ref([])
const scriptOptionsLoading = ref(false)

async function loadScriptOptions() {
  scriptOptionsLoading.value = true
  try {
    const res = await getApiScriptList({ page: 1, size: 200 })
    scriptOptions.value = (res && res.records) || []
  } catch (e) {
    scriptOptions.value = []
    ElMessage.warning('脚本列表加载失败：' + (e.message || e))
  } finally {
    scriptOptionsLoading.value = false
  }
  // 已绑定的脚本不在列表中（已删除或加载失败）时，插入占位项避免下拉框只显示一串ID
  const boundId = editForm.resultScriptId
  if (boundId && String(boundId) !== '0' && !scriptOptions.value.some(s => String(s.id) === String(boundId))) {
    scriptOptions.value.unshift({
      id: boundId,
      scriptName: `脚本不存在或已删除（ID: ${boundId}）`,
      scriptCode: ''
    })
  }
}

// cron 表达式预览
const cronPreviewTimes = ref([])
const cronPreviewError = ref('')
const cronPreviewLoading = ref(false)

async function handleCronPreview() {
  cronPreviewTimes.value = []
  cronPreviewError.value = ''
  const expression = (editForm.triggerConfig || '').trim()
  if (!expression) return
  cronPreviewLoading.value = true
  try {
    cronPreviewTimes.value = await previewCronTimes(expression, 5) || []
  } catch (e) {
    cronPreviewError.value = e.message || 'cron 表达式不合法'
  } finally {
    cronPreviewLoading.value = false
  }
}

function handleTriggerTypeChange() {
  cronPreviewTimes.value = []
  cronPreviewError.value = ''
}

// 流程入参表格数据（存于 wf_api_param 参数表，保存时随 inputParamList 提交）
const flowParams = ref([])

// 流程出参表格数据（存于 wf_api_param 参数表，保存时随 outputParamList 提交）
const flowOutputParams = ref([])

const searchForm = reactive({ keyword: '', status: '', triggerType: '', executionMode: '', showAllVersions: false })
const pagination = reactive({ page: 1, size: 10, total: 0 })
const tableData = ref([])

// 流程目录（复用流程应用）
const UNGROUPED = '__ungrouped__'
const appList = ref([])
const ungroupedCount = ref(0)
const selectedAppCode = ref('')
const appDialogVisible = ref(false)
const appSaving = ref(false)
const appForm = reactive({ id: null, appCode: '', appName: '', description: '', sortNo: 0 })

// 目录面板折叠状态（localStorage 记忆）
const catalogCollapsed = ref(localStorage.getItem('fd-catalog-collapsed') === '1')

function toggleCatalog(collapsed) {
  catalogCollapsed.value = collapsed
  localStorage.setItem('fd-catalog-collapsed', collapsed ? '1' : '0')
}

// 「全部流程」计数 = 各目录流程数 + 未分组数（同流程多版本只计一次）
const catalogTotalCount = computed(() =>
  appList.value.reduce((sum, app) => sum + (Number(app.flowCount) || 0), 0) + ungroupedCount.value
)

async function loadAppList() {
  try {
    const res = await getFlowAppList()
    appList.value = (res && res.apps) || []
    ungroupedCount.value = Number(res && res.ungroupedCount) || 0
  } catch (e) {
    console.error('加载流程目录失败', e)
  }
}

function selectCatalog(code) {
  if (selectedAppCode.value === code) return
  selectedAppCode.value = code
  pagination.page = 1
  handleSearch()
}

function handleAddApp() {
  Object.assign(appForm, { id: null, appCode: '', appName: '', description: '', sortNo: 0 })
  appDialogVisible.value = true
}

function handleEditApp(app) {
  Object.assign(appForm, {
    id: app.id,
    appCode: app.appCode,
    appName: app.appName,
    description: app.description || '',
    sortNo: app.sortNo ?? 0
  })
  appDialogVisible.value = true
}

async function confirmApp() {
  if (!appForm.id && !(appForm.appCode || '').trim()) {
    ElMessage.warning('请输入目录编码')
    return
  }
  if (!(appForm.appName || '').trim()) {
    ElMessage.warning('请输入目录名称')
    return
  }
  appSaving.value = true
  try {
    await saveFlowApp({
      id: appForm.id || undefined,
      appCode: (appForm.appCode || '').trim(),
      appName: (appForm.appName || '').trim(),
      description: appForm.description || '',
      sortNo: appForm.sortNo
    })
    ElMessage.success('保存成功')
    appDialogVisible.value = false
    loadAppList()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || e))
  } finally {
    appSaving.value = false
  }
}

async function handleDeleteApp(app) {
  try {
    await ElMessageBox.confirm(
      `确认删除目录「${app.appName}」？目录下仍有流程时无法删除。`,
      '删除确认',
      { type: 'warning' }
    )
  } catch (e) {
    return
  }
  try {
    await deleteFlowApp(app.id)
    ElMessage.success('删除成功')
    // 当前正筛选被删目录时切回全部流程
    if (selectedAppCode.value === app.appCode) {
      selectedAppCode.value = ''
      pagination.page = 1
      handleSearch()
    }
    loadAppList()
  } catch (e) {
    ElMessage.error('删除失败: ' + (e.message || e))
  }
}

// 同步调试
const syncDebugVisible = ref(false)
const syncDebugLoading = ref(false)
const syncDebugFormRef = ref(null)
const syncDebugForm = reactive({
  flowCode: '',
  flowName: '',
  businessKey: '',
  timeoutMs: 30000,
  contentType: 'application/json',
  // JSON 模式：用大文本框
  variablesJson: '',
  // 表单模式：键值对列表，每项 { key, value }
  formParams: [{ key: '', value: '' }]
})
const syncDebugResult = ref(null)
const syncDebugSuccess = ref(false)

// ============ 预览：根据 contentType 切换输入方式和预览 ============
// 把表单键值对数组转成对象（过滤空 key）
const formParamsToObj = () => {
  const obj = {}
  syncDebugForm.formParams.forEach(p => {
    if (p.key && p.key.trim()) {
      obj[p.key.trim()] = p.value ?? ''
    }
  })
  return obj
}

const syncDebugPreview = computed(() => {
  let obj = {}
  let parseError = null

  if (syncDebugForm.contentType === 'application/json') {
    try {
      obj = JSON.parse(syncDebugForm.variablesJson || '{}')
    } catch (e) {
      parseError = 'JSON 解析错误: ' + e.message
    }
  } else {
    obj = formParamsToObj()
  }

  if (syncDebugForm.contentType === 'application/json') {
    return parseError
      ? { error: parseError }
      : { mime: 'application/json', body: JSON.stringify(obj, null, 2) }
  } else {
    const params = new URLSearchParams()
    Object.entries(obj).forEach(([k, v]) => {
      if (v !== undefined && v !== null) {
        params.append(k, typeof v === 'object' ? JSON.stringify(v) : String(v))
      }
    })
    return { mime: 'application/x-www-form-urlencoded', body: params.toString() }
  }
})

function addFormParam() {
  syncDebugForm.formParams.push({ key: '', value: '' })
}
function removeFormParam(idx) {
  syncDebugForm.formParams.splice(idx, 1)
  if (syncDebugForm.formParams.length === 0) {
    syncDebugForm.formParams.push({ key: '', value: '' })
  }
}

// 历史版本
const versionVisible = ref(false)
const versionLoading = ref(false)
const versionFlowName = ref('')
const versionData = ref([])

function triggerLabel(type) {
  const map = { manual: '手动', cron: '定时', event: '事件' }
  return map[type] || '手动'
}

function executionModeLabel(mode) {
  const map = { ASYNC: '异步', SYNC: '同步' }
  return map[mode] || '异步'
}

function statusLabel(status) {
  const map = { 1: '已发布', 0: '草稿', 2: '已下线' }
  return map[status] || '未知'
}

function statusClass(status) {
  const map = { 1: 'published', 0: 'draft', 2: 'offline' }
  return map[status] || 'draft'
}

function formatTime(time) {
  if (!time) return '-'
  return time.replace('T', ' ').substring(0, 19)
}

async function handleSearch() {
  loading.value = true
  try {
    const res = await getFlowDefinitionList({
      page: pagination.page,
      size: pagination.size,
      keyword: searchForm.keyword || undefined,
      status: searchForm.status !== '' ? searchForm.status : undefined,
      triggerType: searchForm.triggerType || undefined,
      executionMode: searchForm.executionMode || undefined,
      appCode: selectedAppCode.value && selectedAppCode.value !== UNGROUPED ? selectedAppCode.value : undefined,
      ungrouped: selectedAppCode.value === UNGROUPED ? true : undefined,
      showAllVersions: searchForm.showAllVersions || undefined
    })
    if (res && res.records) {
      tableData.value = res.records
      pagination.total = Number(res.total) || 0
    }
  } catch (e) {
    console.error('加载失败', e)
  } finally {
    loading.value = false
  }
}

function handleReset() {
  searchForm.keyword = ''
  searchForm.status = ''
  searchForm.triggerType = ''
  searchForm.executionMode = ''
  searchForm.showAllVersions = false
  pagination.page = 1
  handleSearch()
}

function handleCreate() {
  router.push('/workflow/designer')
}

function handleDesign(row) {
  router.push({ path: '/workflow/designer', query: { id: row.id } })
}

async function handlePublish(row) {
  try {
    await ElMessageBox.confirm(`确认发布流程「${row.flowName}」v${row.version}？发布后该版本将不可修改。`, '发布确认', { type: 'warning' })
    const newId= await publishFlowDefinition(row.id)
    // 如果返回了新的ID，说明创建了新版，跳转过去
    if (newId && newId !== row.id) {
      ElMessage.success('已创建新版本并发布')
      router.push({ path: '/workflow/designer', query: { id: newId } })
    } else {
      row.status = 1
      ElMessage.success('流程发布成功')
    }
    handleSearch()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('发布失败: ' + (e.message || e))
  }
}

async function handleOffline(row) {
  try {
    await ElMessageBox.confirm(`确认下线流程「${row.flowName}」v${row.version}？`, '下线确认', { type: 'warning' })
    await offlineFlowDefinition(row.id)
    row.status = 2
    ElMessage.success('流程已下线')
    handleSearch()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('下线失败: ' + (e.message || e))
  }
}

// 定时任务启停（:model-value 单向绑定，确认后才改数据，取消则开关自动回弹）
const cronSwitchLoading = ref(null)

async function handleCronToggle(row, enabled) {
  const action = enabled ? '启动' : '停止'
  try {
    await ElMessageBox.confirm(
      enabled
        ? `确认启动流程「${row.flowName}」的定时任务？启动后将按 cron 表达式 [${row.triggerConfig}] 触发。`
        : `确认停止流程「${row.flowName}」的定时任务？停止后将不再定时触发。`,
      `定时任务${action}确认`,
      { type: 'warning' }
    )
  } catch (e) {
    return
  }
  cronSwitchLoading.value = row.id
  try {
    await updateCronStatus(row.id, enabled)
    row.cronEnabled = enabled ? 1 : 0
    ElMessage.success(`定时任务已${action}`)
  } catch (e) {
    ElMessage.error(`${action}失败: ` + (e.message || e))
  } finally {
    cronSwitchLoading.value = null
  }
}

// 手动执行一次：已发布的流程随时可触发，与定时任务开关无关（定时停止≠不能手动跑）
async function handleRunOnce(row) {
  try {
    await ElMessageBox.confirm(
      `确认手动执行一次流程「${row.flowName}」v${row.version}？将立即创建一个流程实例，不影响定时任务开关状态。`,
      '执行确认',
      { type: 'info' }
    )
  } catch (e) {
    return
  }
  try {
    await startFlowInstance(row.id)
    ElMessage.success('流程实例已启动，可到「流程实例」页查看执行情况')
  } catch (e) {
    ElMessage.error('执行失败: ' + (e.message || e))
  }
}

async function handleCopyVersion(row) {
  try {
    await ElMessageBox.confirm(`基于「${row.flowName}」v${row.version} 创建新版本？`, '创建新版本', { type: 'info' })
    const newId = await copyFlowDefinition(row.id)
    ElMessage.success('新版本创建成功')
    router.push({ path: '/workflow/designer', query: { id: newId } })
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('创建失败: ' + (e.message || e))
  }
}

// 复制为全新流程
const duplicateVisible = ref(false)
const duplicateLoading = ref(false)
const duplicateForm = reactive({ id: null, flowName: '', flowCode: '' })

function handleDuplicate(row) {
  duplicateForm.id = row.id
  duplicateForm.flowName = row.flowName + '-副本'
  duplicateForm.flowCode = ''
  duplicateVisible.value = true
}

async function submitDuplicate() {
  if (!duplicateForm.flowName || !duplicateForm.flowName.trim()) {
    ElMessage.warning('请输入新流程名称')
    return
  }
  if (!duplicateForm.flowCode || !duplicateForm.flowCode.trim()) {
    ElMessage.warning('请输入新流程编码')
    return
  }
  duplicateLoading.value = true
  try {
    const newId = await duplicateFlowDefinition(duplicateForm.id, {
      flowName: duplicateForm.flowName.trim(),
      flowCode: duplicateForm.flowCode.trim()
    })
    ElMessage.success('流程复制成功')
    duplicateVisible.value = false
    router.push({ path: '/workflow/designer', query: { id: newId } })
  } catch (e) {
    ElMessage.error('复制失败: ' + (e.message || e))
  } finally {
    duplicateLoading.value = false
  }
}

async function handleViewVersions(row) {
  versionFlowName.value = row.flowName
  versionVisible.value = true
  versionLoading.value = true
  try {
    const res = await getFlowVersions(row.flowCode)
    versionData.value = res || []
  } catch (e) {
    ElMessage.error('加载历史版本失败')
  } finally {
    versionLoading.value = false
  }
}

async function handleEdit(row) {
  Object.assign(editForm, {
    id: row.id,
    flowCode: row.flowCode,
    flowName: row.flowName,
    itemCode: row.itemCode,
    appCode: row.appCode || '',
    executionMode: row.executionMode || 'ASYNC',
    triggerType: row.triggerType || 'manual',
    triggerConfig: row.triggerConfig || '',
    version: row.version,
    inputParams: row.inputParams || '',
    outputParams: row.outputParams || '',
    // 未配置时后端存 0（序列化为字符串 "0"），统一归空避免被当作已绑定脚本
    resultScriptId: (row.resultScriptId && String(row.resultScriptId) !== '0') ? row.resultScriptId : null,
    resultContentType: row.resultContentType || ''
  })
  cronPreviewTimes.value = []
  cronPreviewError.value = ''
  // 流程参数存于参数表，拉详情获取；存量未迁移数据回退解析旧格式 inputParams JSON
  let detail = null
  try {
    detail = await getFlowDefinitionDetail(row.id)
  } catch (e) {
    detail = null
  }
  const inputList = detail && detail.inputParamList
  flowParams.value = (inputList && inputList.length)
    ? paramListToTable(inputList)
    : parseInputParamsToTable(row.inputParams)
  const outputList = detail && detail.outputParamList
  flowOutputParams.value = (outputList && outputList.length)
    ? paramListToTable(outputList)
    : parseInputParamsToTable(row.outputParams)
  await loadScriptOptions()
  editVisible.value = true
}

function convertParamValue(val, type) {
  if (type === 'int') return parseInt(val, 10) || 0
  if (type === 'double') return parseFloat(val) || 0
  if (type === 'boolean') return val === 'true' || val === '1' || val === true
  if (type === 'object') return {}
  if (type === 'array') return []
  return val
}

function buildObjectValue(params, parentIdx) {
  const parent = params[parentIdx]
  const isArray = parent && parent.dataType === 'array'
  const item = {}
  params.forEach((p, idx) => {
    if (p.parentIndex !== parentIdx) return
    if (!p.paramKey || !p.paramKey.trim()) return
    if (p.dataType === 'object' || p.dataType === 'array') {
      item[p.paramKey] = buildObjectValue(params, idx)
    } else {
      item[p.paramKey] = convertParamValue(p.defaultValue, p.dataType)
    }
  })
  return isArray ? (Object.keys(item).length > 0 ? [item] : []) : item
}

function unflattenParams(params) {
  const result = {}
  params.forEach((p, idx) => {
    if (p.parentIndex !== undefined && p.parentIndex !== null) return
    if (!p.paramKey || !p.paramKey.trim()) return
    if (p.dataType === 'object' || p.dataType === 'array') {
      result[p.paramKey] = buildObjectValue(params, idx)
    } else {
      result[p.paramKey] = convertParamValue(p.defaultValue, p.dataType)
    }
  })
  return result
}

function flattenObjectToTable(obj, parentIndex = null, result = []) {
  if (obj === null || typeof obj !== 'object') return result
  if (Array.isArray(obj)) {
    const currentIndex = result.length
    result.push({ paramKey: '', paramName: '', dataType: 'array', defaultValue: '', parentIndex })
    if (obj.length > 0 && obj[0] !== null && typeof obj[0] === 'object' && !Array.isArray(obj[0])) {
      flattenObjectToTable(obj[0], currentIndex, result)
    }
    return result
  }
  for (const [key, value] of Object.entries(obj)) {
    const currentIndex = result.length
    if (Array.isArray(value)) {
      result.push({ paramKey: key, paramName: '', dataType: 'array', defaultValue: '', parentIndex })
      if (value.length > 0 && value[0] !== null && typeof value[0] === 'object' && !Array.isArray(value[0])) {
        flattenObjectToTable(value[0], currentIndex, result)
      }
    } else if (value !== null && typeof value === 'object') {
      result.push({ paramKey: key, paramName: '', dataType: 'object', defaultValue: '', parentIndex })
      flattenObjectToTable(value, currentIndex, result)
    } else {
      let dataType = 'string'
      if (typeof value === 'number') dataType = Number.isInteger(value) ? 'int' : 'double'
      else if (typeof value === 'boolean') dataType = 'boolean'
      result.push({ paramKey: key, paramName: '', dataType, defaultValue: String(value), parentIndex })
    }
  }
  return result
}

function parseInputParamsToTable(inputParams) {
  if (!inputParams) return []
  try {
    const obj = JSON.parse(inputParams)
    if (typeof obj !== 'object' || obj === null || Array.isArray(obj)) return []
    return flattenObjectToTable(obj)
  } catch (e) {
    return []
  }
}

// 参数表行（parentId 树，已按 sortNo 排序）→ 表格行（parentIndex 扁平结构，保留行ID供增量更新）
function paramListToTable(list) {
  if (!list || !list.length) return []
  const result = []
  const appendChildren = (parentId, parentIndex) => {
    list.filter(p => String(p.parentId || 0) === String(parentId || 0)).forEach(p => {
      const idx = result.length
      result.push({
        id: p.id || null,
        paramKey: p.paramKey || '',
        paramName: p.paramName || '',
        dataType: p.dataType || 'string',
        defaultValue: p.defaultValue || '',
        parentIndex
      })
      appendChildren(p.id, idx)
    })
  }
  appendChildren(0, undefined)
  return result
}

// 表格行 → 参数表行（嵌套关系以 clientId/parentClientId 表达，由后端落库时换成真实ID；
// 已有行携带 id，后端按 id 增量更新而非删了重插）
function tableToParamList(rows) {
  const clientIds = rows.map((p, idx) => (p.id ? 'id_' + p.id : 'new_' + idx))
  return rows
    .map((p, idx) => ({
      id: p.id || null,
      paramKey: (p.paramKey || '').trim(),
      paramName: p.paramName || '',
      dataType: p.dataType || 'string',
      defaultValue: p.defaultValue || '',
      sortNo: idx + 1,
      clientId: clientIds[idx],
      parentClientId: (p.parentIndex !== undefined && p.parentIndex !== null) ? clientIds[p.parentIndex] : null
    }))
    .filter(p => p.paramKey)
}

function addFlowParam() {
  flowParams.value.push({
    paramKey: '',
    paramName: '',
    dataType: 'string',
    defaultValue: '',
    parentIndex: undefined
  })
}

function getFlowParamLevel(row) {
  let level = 0
  let current = row
  while (current && current.parentIndex !== undefined && current.parentIndex !== null) {
    const parent = flowParams.value[current.parentIndex]
    if (!parent) break
    level++
    current = parent
  }
  return level
}

function addChildFlowParam(parentIndex) {
  const parent = flowParams.value[parentIndex]
  if (!parent) return
  flowParams.value.splice(parentIndex + 1, 0, {
    paramKey: '',
    paramName: '',
    dataType: 'string',
    defaultValue: '',
    parentIndex: parentIndex
  })
}

function removeFlowParam(index) {
  const target = flowParams.value[index]
  if (!target) return
  // 收集所有要删除的索引（自身 + 所有后代）
  const toDelete = new Set([index])
  function collect(parentIdx) {
    flowParams.value.forEach((p, idx) => {
      if (toDelete.has(idx)) return
      if (p.parentIndex === parentIdx) {
        toDelete.add(idx)
        collect(idx)
      }
    })
  }
  collect(index)
  // 按从大到小排序，依次删除
  const sorted = Array.from(toDelete).sort((a, b) => b - a)
  sorted.forEach(idx => {
    flowParams.value.splice(idx, 1)
  })
  // 更新幸存者的 parentIndex
  flowParams.value.forEach(p => {
    if (p.parentIndex === undefined || p.parentIndex === null) return
    let offset = 0
    sorted.forEach(d => {
      if (d < p.parentIndex) offset++
    })
    p.parentIndex -= offset
  })
}

// ========== 流程出参相关方法 ==========
function addFlowOutputParam() {
  flowOutputParams.value.push({
    paramKey: '',
    paramName: '',
    dataType: 'string',
    defaultValue: '',
    parentIndex: undefined
  })
}

function getFlowOutputParamLevel(row) {
  let level = 0
  let current = row
  while (current && current.parentIndex !== undefined && current.parentIndex !== null) {
    const parent = flowOutputParams.value[current.parentIndex]
    if (!parent) break
    level++
    current = parent
  }
  return level
}

function addChildFlowOutputParam(parentIndex) {
  const parent = flowOutputParams.value[parentIndex]
  if (!parent) return
  flowOutputParams.value.splice(parentIndex + 1, 0, {
    paramKey: '',
    paramName: '',
    dataType: 'string',
    defaultValue: '',
    parentIndex: parentIndex
  })
}

function removeFlowOutputParam(index) {
  const target = flowOutputParams.value[index]
  if (!target) return
  const toDelete = new Set([index])
  function collect(parentIdx) {
    flowOutputParams.value.forEach((p, idx) => {
      if (toDelete.has(idx)) return
      if (p.parentIndex === parentIdx) {
        toDelete.add(idx)
        collect(idx)
      }
    })
  }
  collect(index)
  const sorted = Array.from(toDelete).sort((a, b) => b - a)
  sorted.forEach(idx => {
    flowOutputParams.value.splice(idx, 1)
  })
  flowOutputParams.value.forEach(p => {
    if (p.parentIndex === undefined || p.parentIndex === null) return
    let offset = 0
    sorted.forEach(d => {
      if (d < p.parentIndex) offset++
    })
    p.parentIndex -= offset
  })
}

async function confirmEdit() {
  if (editForm.triggerType === 'cron' && !(editForm.triggerConfig || '').trim()) {
    ElMessage.warning('定时触发必须配置 cron 表达式')
    return
  }
  editLoading.value = true
  try {
    // 将参数表格组装为 JSON
    const built = unflattenParams(flowParams.value)
    const inputParamsJson = Object.keys(built).length > 0 ? JSON.stringify(built) : ''
    editForm.inputParams = inputParamsJson

    const outputBuilt = unflattenParams(flowOutputParams.value)
    const outputParamsJson = Object.keys(outputBuilt).length > 0 ? JSON.stringify(outputBuilt) : ''
    editForm.outputParams = outputParamsJson

    await saveFlowDefinition({
      id: editForm.id,
      flowName: editForm.flowName,
      itemCode: editForm.itemCode,
      // 空串表示清除归属（后端语义：null=保留原归属，空串=移入未分组）
      appCode: editForm.appCode || '',
      executionMode: editForm.executionMode,
      triggerType: editForm.triggerType,
      triggerConfig: editForm.triggerType === 'cron' ? (editForm.triggerConfig || '').trim() : undefined,
      version: editForm.version,
      // 编辑弹窗总是全量提交组装结果：空串/空列表表示用户已清空，不能传 undefined
      // （undefined 会触发后端"未传字段保留旧值"逻辑，导致删掉的参数保存后又恢复）
      // inputParams/outputParams 为旧格式 JSON，双写用于运行时兼容回退；
      // 参数真源是 inputParamList/outputParamList（存 wf_api_param 参数表）
      inputParams: editForm.inputParams,
      outputParams: editForm.outputParams,
      inputParamList: tableToParamList(flowParams.value),
      outputParamList: tableToParamList(flowOutputParams.value),
      // 响应脚本：未选择时传 0 表示清除（后端 updateById 忽略 null 字段，0 语义为未配置）
      resultScriptId: editForm.resultScriptId || 0,
      resultContentType: editForm.resultScriptId ? (editForm.resultContentType || '') : ''
    })
    ElMessage.success('保存成功')
    editVisible.value = false
    handleSearch()
    loadAppList()
  } catch (e) {
    ElMessage.error('保存失败: ' + (e.message || e))
  } finally {
    editLoading.value = false
  }
}

async function handleDelete(row) {
  try {
    await ElMessageBox.confirm(`确认删除流程「${row.flowName}」v${row.version}？删除后不可恢复。`, '删除确认', { type: 'warning' })
    await deleteFlowDefinition(row.id)
    ElMessage.success('删除成功')
    handleSearch()
    loadAppList()
  } catch (e) {
    if (e !== 'cancel') ElMessage.error('删除失败: ' + (e.message || e))
  }
}

async function handleSyncDebug(row) {
  // 如果流程定义了默认入参，格式化后带入调试窗口
  // 默认入参真源是参数表（详情接口返回），存量未迁移数据回退旧格式 inputParams JSON
  let defaultVars = ''
  let defaultFormParams = [{ key: '', value: '' }]
  let detail = null
  try {
    detail = await getFlowDefinitionDetail(row.id)
  } catch (e) {
    detail = null
  }
  const inputList = detail && detail.inputParamList
  if (inputList && inputList.length) {
    const parsed = unflattenParams(paramListToTable(inputList))
    defaultVars = JSON.stringify(parsed, null, 2)
    const entries = Object.entries(parsed)
    defaultFormParams = entries.length > 0
      ? entries.map(([k, v]) => ({ key: k, value: typeof v === 'string' ? v : JSON.stringify(v) }))
      : [{ key: '', value: '' }]
  } else if (row.inputParams) {
    try {
      const parsed = JSON.parse(row.inputParams)
      defaultVars = JSON.stringify(parsed, null, 2)
      // 同时准备表单模式的初始值（简单的字符串键值对）
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        const entries = Object.entries(parsed)
        defaultFormParams = entries.length > 0
          ? entries.map(([k, v]) => ({ key: k, value: typeof v === 'string' ? v : JSON.stringify(v) }))
          : [{ key: '', value: '' }]
      }
    } catch (e) {
      defaultVars = row.inputParams
    }
  }
  Object.assign(syncDebugForm, {
    flowCode: row.flowCode,
    flowName: row.flowName,
    businessKey: '',
    timeoutMs: 30000,
    variablesJson: defaultVars,
    formParams: defaultFormParams,
    contentType: 'application/json'
  })
  syncDebugResult.value = null
  syncDebugSuccess.value = false
  syncDebugVisible.value = true
}

async function confirmSyncDebug() {
  let variables = {}

  if (syncDebugForm.contentType === 'application/json') {
    if (syncDebugForm.variablesJson && syncDebugForm.variablesJson.trim()) {
      try {
        variables = JSON.parse(syncDebugForm.variablesJson.trim())
        if (typeof variables !== 'object' || variables === null || Array.isArray(variables)) {
          ElMessage.warning('上下文变量必须是 JSON 对象')
          return
        }
      } catch (e) {
        ElMessage.warning('上下文变量 JSON 格式错误: ' + e.message)
        return
      }
    }
  } else {
    // 表单模式：从键值对列表组装
    variables = formParamsToObj()
    if (Object.keys(variables).length === 0) {
      ElMessage.warning('请至少填写一个表单参数')
      return
    }
  }

  syncDebugLoading.value = true
  syncDebugResult.value = null
  try {
    const res = await executeSyncFlow({
      flowCode: syncDebugForm.flowCode,
      businessKey: syncDebugForm.businessKey || undefined,
      ...variables,   // 注意：表单模式下直接把参数平铺进 body，不用包 variables
      timeoutMs: syncDebugForm.timeoutMs
    }, syncDebugForm.contentType)
    syncDebugResult.value = res
    syncDebugSuccess.value = true
    ElMessage.success('同步执行成功')
  } catch (e) {
    syncDebugResult.value = { error: e.message || '执行失败' }
    syncDebugSuccess.value = false
  } finally {
    syncDebugLoading.value = false
  }
}

onMounted(() => {
  loadAppList()
  handleSearch()
})
</script>

<style scoped lang="scss">
// 目录布局：左侧目录面板 + 右侧主内容
.fd-layout {
  display: flex;
  gap: 20px;
  align-items: flex-start;
}

.fd-catalog {
  width: 220px;
  flex-shrink: 0;
  background: #fff;
  border: 1px solid var(--rf-border-light, #edf0f4);
  border-radius: 10px;
  padding: 14px 10px;
  position: sticky;
  top: 0;

  .catalog-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 0 8px 10px;
    border-bottom: 1px solid #f1f5f9;
    margin-bottom: 8px;

    .catalog-title {
      font-size: 13px;
      font-weight: 700;
      color: var(--rf-text-secondary);
      letter-spacing: 0.02em;
    }

    .catalog-header-ops {
      display: inline-flex;
      gap: 6px;
    }

    .catalog-add-btn {
      width: 24px;
      height: 24px;
      border-radius: 6px;
      border: none;
      background: var(--rf-primary-light, #eff6ff);
      color: var(--rf-primary, #2563eb);
      cursor: pointer;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      transition: all 0.15s;

      &:hover {
        background: var(--rf-primary, #2563eb);
        color: #fff;
      }
    }
  }

  .catalog-item {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 8px 10px;
    border-radius: 8px;
    cursor: pointer;
    font-size: 13px;
    color: var(--rf-text-main);
    transition: background 0.15s;
    position: relative;

    .catalog-icon {
      flex-shrink: 0;
      color: var(--rf-text-muted);
      font-size: 15px;
    }

    .catalog-name {
      flex: 1;
      overflow: hidden;
      text-overflow: ellipsis;
      white-space: nowrap;
    }

    .catalog-count {
      flex-shrink: 0;
      font-size: 11px;
      color: var(--rf-text-muted);
      background: #f1f5f9;
      border-radius: 8px;
      padding: 1px 7px;
      min-width: 22px;
      text-align: center;
    }

    .catalog-ops {
      position: absolute;
      right: 8px;
      top: 50%;
      transform: translateY(-50%);
      display: none;
      gap: 6px;
      background: inherit;
      padding-left: 4px;

      .el-icon {
        font-size: 13px;
        color: var(--rf-text-muted);

        &:hover {
          color: var(--rf-primary, #2563eb);
        }
      }
    }

    &:hover {
      background: #f8fafc;

      .catalog-count {
        visibility: hidden;
      }

      .catalog-ops {
        display: inline-flex;
      }
    }

    &.active {
      background: var(--rf-primary-light, #eff6ff);
      color: var(--rf-primary, #2563eb);
      font-weight: 600;

      .catalog-icon {
        color: var(--rf-primary, #2563eb);
      }

      .catalog-count {
        background: rgba(37, 99, 235, 0.12);
        color: var(--rf-primary, #2563eb);
      }
    }

    &.ungrouped {
      border-top: 1px dashed #e2e8f0;
      margin-top: 6px;
      padding-top: 10px;
      border-radius: 0 0 8px 8px;
    }
  }
}

.fd-main {
  flex: 1;
  min-width: 0;
}

// 目录收起后的窄展开条
.fd-catalog-collapsed {
  width: 36px;
  flex-shrink: 0;
  background: #fff;
  border: 1px solid var(--rf-border-light, #edf0f4);
  border-radius: 10px;
  padding: 12px 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  cursor: pointer;
  color: var(--rf-text-muted);
  position: sticky;
  top: 0;
  transition: all 0.15s;

  &:hover {
    color: var(--rf-primary, #2563eb);
    border-color: var(--rf-primary, #2563eb);
  }

  .collapsed-label {
    writing-mode: vertical-lr;
    font-size: 12px;
    letter-spacing: 0.2em;
  }
}

.edit-dialog {
  :deep(.el-dialog__header) {
    padding: 20px 24px 12px;
    margin-right: 0;
    border-bottom: 1px solid #f1f5f9;

    .el-dialog__title {
      font-size: 16px;
      font-weight: 700;
      color: var(--rf-text-main);
      letter-spacing: -0.01em;
    }
  }

  :deep(.el-dialog__body) {
    padding: 24px;
  }

  :deep(.el-dialog__footer) {
    padding: 12px 24px 20px;
    border-top: 1px solid #f1f5f9;
  }
}

.edit-form {
  :deep(.el-form-item__label) {
    font-size: 13px;
    font-weight: 500;
    color: var(--rf-text-secondary);
  }
}

.cron-preview {
  width: 100%;
  margin-top: 4px;

  .cron-tip {
    font-size: 12px;
    color: var(--rf-text-muted);
  }

  .cron-time-item {
    font-size: 12px;
    font-family: monospace;
    color: var(--rf-text-secondary);
    line-height: 20px;
  }

  .cron-error {
    font-size: 12px;
    color: #f56c6c;
    margin-left: 8px;
  }
}

// 空状态插槽样式
.rf-data-table {
  :deep(.el-table__empty-block) {
    // 去掉全局样式带来的虚线圆圈伪元素
    &::before {
      display: none !important;
    }
  }
}

.param-table-wrapper {
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 12px;
  background: #fafafa;
}
.param-toolbar {
  display: flex;
  justify-content: flex-end;
  margin-bottom: 8px;
}
.param-empty {
  text-align: center;
  color: #94a3b8;
  font-size: 12px;
  padding: 16px 0;
}
.form-item-tip {
  font-size: 12px;
  color: #94a3b8;
  line-height: 1.5;
  margin-top: 4px;
}
.param-key-cell {
  position: relative;
}
.param-key-cell.has-indent {
  border-left: 2px solid #94a3b8;
  margin-left: 4px;
  padding-left: 10px !important;
}

.rf-actions {
  .action-btn.info {
    color: #3b82f6;
    &:hover { background: #dbeafe; }
  }
}

.sync-result {
  margin-top: 16px;
  border: 1px solid #e2e8f0;
  border-radius: 8px;
  overflow: hidden;

  .sync-result-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 10px 14px;
    background: #f8fafc;
    border-bottom: 1px solid #e2e8f0;

    .sync-result-title {
      font-size: 13px;
      font-weight: 600;
      color: var(--rf-text-main);
    }
  }

  .sync-result-body {
    margin: 0;
    padding: 14px;
    max-height: 320px;
    overflow: auto;
    font-size: 12px;
    line-height: 1.6;
    color: var(--rf-text-secondary);
    background: #ffffff;
    font-family: 'SFMono-Regular', Consolas, 'Liberation Mono', Menlo, monospace;
  }

  .form-params-list {
    width: 100%;
    display: flex;
    flex-direction: column;
    gap: 6px;
  }
  .form-param-row {
    display: flex;
    gap: 8px;
    align-items: center;
  }
  .form-param-key {
    width: 180px;
    flex-shrink: 0;
  }
  .form-param-value {
    flex: 1;
    min-width: 0;
  }
}
</style>
