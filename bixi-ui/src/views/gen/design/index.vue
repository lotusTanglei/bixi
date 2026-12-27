<template>
	<div class="layout-padding">
		<div class="layout-padding-auto layout-padding-view">
			<el-result
				icon="warning"
				title="表单设计功能已下线"
				sub-title="该页面依赖的表单配置后端接口尚未实现，入口已停用。"
			>
				<template #extra>
					<el-alert
						type="info"
						:closable="false"
						show-icon
						title="请返回「生成页面」使用现有代码生成与预览流程；恢复条件见 views/gen/design/README.md。"
					/>
				</template>
			</el-result>
		</div>
	</div>
</template>

<script setup lang="ts" name="genFormDesignUnavailable">
// FRONTEND-02：原表单设计页依赖的后端表单配置接口从未实现，入口已通过 SQL 补丁下线。
// 此静态页面不发起任何接口请求，用于旧库尚未应用补丁时给出明确提示。
</script>
