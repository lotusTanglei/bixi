import request from '/@/utils/request';

export function fetchList(query?: Object) {
	return request({
		url: '/gen/table/page',
		method: 'get',
		params: query,
	});
}

export function addObj(obj?: Object) {
	return request({
		url: '/gen/table',
		method: 'post',
		data: obj,
	});
}

export function getObj(id?: string) {
	return request({
		url: '/gen/table/' + id,
		method: 'get',
	});
}

export function delObj(id?: string) {
	return request({
		url: '/gen/table/' + id,
		method: 'delete',
	});
}

export function putObj(obj?: Object) {
	return request({
		url: '/gen/table',
		method: 'put',
		data: obj,
	});
}

export const useSyncTableApi = (dsName: string, tableName: string) => {
	return request.post('/gen/table/sync/' + dsName + '/' + tableName);
};

export const useTableApi = (dsName: string, tableName: string) => {
	return request.post('/gen/table/' + dsName + '/' + tableName);
};

export const useListTableApi = (dsName: string) => {
	return request.get('/gen/table/list/' + dsName);
};

export const useListTableColumnApi = (dsName: string, tableName: string) => {
	return request.get('/gen/table/column/' + dsName + '/' + tableName);
};

export const useTableFieldSubmitApi = (dsName: string, tableName: string, fieldList: any) => {
	return request.put('/gen/table/field/' + dsName + '/' + tableName, fieldList);
};

export const useGeneratorCodeApi = (data: { tableIds: Array<string | number>; templateVersion: string; overwrite: boolean }) => {
	return request({
		url: '/gen/generator/code',
		method: 'post',
		data,
	});
};

export const useGeneratorPreviewApi = async (tableId: any) => {
	const response = await request({
		url: '/gen/generator/preview',
		method: 'get',
		params: { tableId: tableId },
	});
	// 后端 /generator/preview 实际返回裸文件数组；同时兼容 R.data 包装形态
	return Array.isArray(response) ? response : Array.isArray(response?.data) ? response.data : [];
};

export function fetchDictList() {
	return request({
		url: '/admin/dict/list',
		method: 'get',
	});
}
