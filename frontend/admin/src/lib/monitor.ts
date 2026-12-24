export const DEGRADED_SECTION_LABELS: Record<string, string> = {
  CALC_STATS: '飞行计划计算统计',
  SYNC_RUNS: '气象与 NOTAM 同步任务',
  AIRAC: 'AIRAC 周期数据',
  SERVICES: '服务健康探针',
};

export function formatDegradedSections(sections: string[]): string {
  return sections.map((section) => DEGRADED_SECTION_LABELS[section] ?? section).join('、');
}

export const DATASET_LABELS: Record<string, string> = {
  WEATHER: '气象',
  NOTAM: '航行通告',
};

export const JOB_STATUS_LABELS: Record<string, string> = {
  RUNNING: '运行中',
  SUCCESS: '成功',
  FAILED: '失败',
  PARTIAL: '部分成功',
};

export function jobStatusColor(status: string): 'blue' | 'green' | 'red' | 'orange' | 'grey' {
  switch (status) {
    case 'SUCCESS':
      return 'green';
    case 'FAILED':
      return 'red';
    case 'RUNNING':
      return 'blue';
    case 'PARTIAL':
      return 'orange';
    default:
      return 'grey';
  }
}

export const SERVICE_STATUS_LABELS: Record<string, string> = {
  UP: '正常',
  DEGRADED: '降级',
  DOWN: '不可用',
};

export function serviceStatusColor(status: string): 'green' | 'orange' | 'red' | 'grey' {
  switch (status) {
    case 'UP':
      return 'green';
    case 'DEGRADED':
      return 'orange';
    case 'DOWN':
      return 'red';
    default:
      return 'grey';
  }
}
