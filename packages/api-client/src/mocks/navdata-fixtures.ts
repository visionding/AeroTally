import type {
  AircraftType,
  AirwayDetail,
  AirportDetail,
  FuelPolicy,
  NavdataCycle,
  Waypoint,
} from '../generated/navdata-model';

function airport(
  icao: string,
  iata: string,
  name: string,
  city: string,
  country: string,
  lat: number,
  lon: number,
  elevationFt: number,
  tz: string,
  runways: Array<[string, number, number]>,
): AirportDetail {
  return {
    icao,
    iata,
    name,
    city,
    country,
    lat,
    lon,
    elevationFt,
    tz,
    status: 'ACTIVE',
    runways: runways.map(([designator, lengthM, headingDeg]) => ({
      designator,
      lengthM,
      headingDeg,
      surface: 'CONCRETE',
      ils: true,
    })),
  };
}

export const MOCK_NAVDATA_CYCLE: NavdataCycle = {
  airacCode: 'DEMO-2614',
  effectiveFrom: '2026-12-01T00:00:00Z',
  effectiveTo: '2027-01-31T23:59:59Z',
  status: 'ACTIVE',
  publishedAt: '2026-11-25T00:00:00Z',
};

export const MOCK_AIRPORTS: AirportDetail[] = [
  airport('ZSPD', 'PVG', '上海浦东国际机场', '上海', 'CN', 31.1443, 121.8083, 13, 'Asia/Shanghai', [
    ['16R', 3800, 160],
    ['17L', 4000, 170],
  ]),
  airport('ZBAA', 'PEK', '北京首都国际机场', '北京', 'CN', 40.0799, 116.6031, 116, 'Asia/Shanghai', [
    ['18L', 3800, 180],
    ['18R', 3200, 180],
  ]),
  airport('ZBAD', 'PKX', '北京大兴国际机场', '北京', 'CN', 39.5098, 116.4105, 98, 'Asia/Shanghai', [
    ['17L', 3800, 170],
    ['17R', 3800, 170],
  ]),
  airport('ZBTJ', 'TSN', '天津滨海国际机场', '天津', 'CN', 39.1244, 117.3462, 10, 'Asia/Shanghai', [
    ['16R', 3600, 160],
  ]),
  airport('ZBSJ', 'SJW', '石家庄正定国际机场', '石家庄', 'CN', 38.2807, 114.6973, 233, 'Asia/Shanghai', [
    ['15', 3400, 150],
  ]),
  airport('ZGGG', 'CAN', '广州白云国际机场', '广州', 'CN', 23.3924, 113.2988, 50, 'Asia/Shanghai', [
    ['02R', 3800, 20],
    ['01', 3600, 10],
  ]),
  airport('ZGSZ', 'SZX', '深圳宝安国际机场', '深圳', 'CN', 22.6393, 113.8107, 13, 'Asia/Shanghai', [
    ['15', 3400, 150],
  ]),
  airport('ZHHH', 'WUH', '武汉天河国际机场', '武汉', 'CN', 30.7838, 114.2081, 113, 'Asia/Shanghai', [
    ['04', 3400, 40],
  ]),
  airport('ZSSS', 'SHA', '上海虹桥国际机场', '上海', 'CN', 31.1981, 121.3363, 10, 'Asia/Shanghai', [
    ['18L', 3400, 180],
    ['18R', 3300, 180],
  ]),
  airport('ZSNJ', 'NKG', '南京禄口国际机场', '南京', 'CN', 31.742, 118.862, 49, 'Asia/Shanghai', [
    ['06', 3600, 60],
  ]),
  airport('ZSHC', 'HGH', '杭州萧山国际机场', '杭州', 'CN', 30.2295, 120.4344, 23, 'Asia/Shanghai', [
    ['07', 3600, 70],
    ['06', 3400, 60],
  ]),
  airport('ZSNB', 'NGB', '宁波栎社国际机场', '宁波', 'CN', 29.8267, 121.4619, 13, 'Asia/Shanghai', [
    ['13', 3200, 130],
  ]),
  airport('ZSFZ', 'FOC', '福州长乐国际机场', '福州', 'CN', 25.9351, 119.6633, 46, 'Asia/Shanghai', [
    ['03', 3600, 30],
  ]),
  airport('ZSAM', 'XMN', '厦门高崎国际机场', '厦门', 'CN', 24.544, 118.1277, 59, 'Asia/Shanghai', [
    ['05', 3400, 50],
  ]),
  airport('ZGHA', 'CSX', '长沙黄花国际机场', '长沙', 'CN', 28.1892, 113.2196, 217, 'Asia/Shanghai', [
    ['18L', 3800, 180],
  ]),
  airport('ZUCK', 'CKG', '重庆江北国际机场', '重庆', 'CN', 29.7192, 106.6417, 1365, 'Asia/Shanghai', [
    ['02L', 3800, 20],
    ['02R', 3400, 20],
  ]),
  airport('ZUUU', 'CTU', '成都双流国际机场', '成都', 'CN', 30.5785, 103.9471, 1625, 'Asia/Shanghai', [
    ['02L', 3600, 20],
    ['02R', 3600, 20],
  ]),
  airport('ZUTF', 'TFU', '成都天府国际机场', '成都', 'CN', 30.3125, 104.4413, 1490, 'Asia/Shanghai', [
    ['01', 4000, 10],
    ['02', 3800, 20],
  ]),
  airport('ZPPP', 'KMG', '昆明长水国际机场', '昆明', 'CN', 25.1019, 102.9292, 6903, 'Asia/Shanghai', [
    ['03', 4500, 30],
    ['04', 4000, 40],
  ]),
  airport('ZLXY', 'XIY', '西安咸阳国际机场', '西安', 'CN', 34.4471, 108.7516, 1572, 'Asia/Shanghai', [
    ['05L', 3800, 50],
    ['05R', 3800, 50],
  ]),
  airport('ZWWW', 'URC', '乌鲁木齐地窝堡国际机场', '乌鲁木齐', 'CN', 43.9071, 87.4742, 2125, 'Asia/Shanghai', [
    ['07', 3600, 70],
  ]),
  airport('ZYTL', 'DLC', '大连周水子国际机场', '大连', 'CN', 38.9657, 121.5386, 107, 'Asia/Shanghai', [
    ['10', 3300, 100],
  ]),
  airport('ZYTX', 'SHE', '沈阳桃仙国际机场', '沈阳', 'CN', 41.6398, 123.4833, 198, 'Asia/Shanghai', [
    ['06', 3200, 60],
  ]),
  airport('ZJSY', 'SYX', '三亚凤凰国际机场', '三亚', 'CN', 18.3029, 109.4123, 92, 'Asia/Shanghai', [
    ['08', 3400, 80],
  ]),
  airport('VHHH', 'HKG', '香港国际机场', '香港', 'CN', 22.308, 113.9185, 28, 'Asia/Hong_Kong', [
    ['07L', 3800, 70],
    ['07R', 3800, 70],
  ]),
  airport('RKSI', 'ICN', '仁川国际机场', '仁川', 'KR', 37.4602, 126.4407, 23, 'Asia/Seoul', [
    ['15L', 3750, 150],
    ['16', 4000, 160],
  ]),
  airport('RJTT', 'HND', '东京羽田国际机场', '东京', 'JP', 35.5494, 139.7798, 35, 'Asia/Tokyo', [
    ['16R', 3000, 160],
    ['04', 2500, 40],
  ]),
  airport('WSSS', 'SIN', '新加坡樟宜机场', '新加坡', 'SG', 1.3644, 103.9915, 22, 'Asia/Singapore', [
    ['02L', 4000, 20],
    ['02C', 4000, 20],
  ]),
];

export const MOCK_AIRCRAFT_TYPES: AircraftType[] = [
  {
    id: 'A320',
    icaoCode: 'A320',
    name: 'Airbus A320-200',
    category: 'NARROW_BODY',
    tasKt: 450,
    fuelFlowKgH: 2400,
    mtowKg: 78000,
    mlwKg: 66000,
    mzfwKg: 62500,
    dowKg: 42100,
    maxFuelKg: 24210,
    runwayLenM: 1800,
  },
  {
    id: 'B738',
    icaoCode: 'B738',
    name: 'Boeing 737-800',
    category: 'NARROW_BODY',
    tasKt: 460,
    fuelFlowKgH: 2500,
    mtowKg: 79010,
    mlwKg: 66360,
    mzfwKg: 62730,
    dowKg: 41400,
    maxFuelKg: 26020,
    runwayLenM: 2000,
  },
  {
    id: 'A359',
    icaoCode: 'A359',
    name: 'Airbus A350-900',
    category: 'WIDE_BODY',
    tasKt: 490,
    fuelFlowKgH: 5800,
    mtowKg: 280000,
    mlwKg: 207000,
    mzfwKg: 195000,
    dowKg: 142000,
    maxFuelKg: 141000,
    runwayLenM: 2600,
  },
  {
    id: 'B789',
    icaoCode: 'B789',
    name: 'Boeing 787-9',
    category: 'WIDE_BODY',
    tasKt: 488,
    fuelFlowKgH: 5400,
    mtowKg: 254000,
    mlwKg: 192000,
    mzfwKg: 181000,
    dowKg: 128000,
    maxFuelKg: 101000,
    runwayLenM: 2600,
  },
  {
    id: 'C919',
    icaoCode: 'C919',
    name: 'COMAC C919',
    category: 'NARROW_BODY',
    tasKt: 450,
    fuelFlowKgH: 2300,
    mtowKg: 75500,
    mlwKg: 66000,
    mzfwKg: 60000,
    dowKg: 43000,
    maxFuelKg: 22000,
    runwayLenM: 1800,
  },
];

export const MOCK_FUEL_POLICIES: FuelPolicy[] = [
  {
    id: 'standard-jet',
    name: '标准喷气机',
    contingencyPct: 5,
    finalReserveMin: 45,
    holdingFlowKgH: 2400,
    taxiKg: 220,
    taxiMin: 15,
    tankeringEnabled: false,
  },
  {
    id: 'conservative',
    name: '保守型',
    contingencyPct: 10,
    finalReserveMin: 60,
    holdingFlowKgH: 3000,
    taxiKg: 300,
    taxiMin: 20,
    tankeringEnabled: false,
  },
  {
    id: 'short-haul',
    name: '短程航线',
    contingencyPct: 5,
    finalReserveMin: 30,
    holdingFlowKgH: 1800,
    taxiKg: 150,
    taxiMin: 10,
    tankeringEnabled: false,
  },
];


export const MOCK_WAYPOINTS: Waypoint[] = [
  { ident: 'PUD', lat: 31.6, lon: 121.3, type: 'FIX', region: 'CN' },
  { ident: 'WHA', lat: 30.8, lon: 114.3, type: 'FIX', region: 'CN' },
  { ident: 'BEMTA', lat: 30.6, lon: 114.9, type: 'FIX', region: 'CN' },
  { ident: 'JTN', lat: 23.3, lon: 113.9, type: 'FIX', region: 'CN' },
  { ident: 'GYA', lat: 28.2, lon: 115.6, type: 'FIX', region: 'CN' },
  { ident: 'LADIX', lat: 34.2, lon: 119.8, type: 'FIX', region: 'CN' },
  { ident: 'EPKAL', lat: 36.2, lon: 118.9, type: 'FIX', region: 'CN' },
  { ident: 'UNTAN', lat: 38.0, lon: 117.8, type: 'FIX', region: 'CN' },
  { ident: 'DOBGA', lat: 39.4, lon: 117.2, type: 'FIX', region: 'CN' },
  { ident: 'ELKUR', lat: 32.8, lon: 120.6, type: 'FIX', region: 'CN' },
  { ident: 'GUSRU', lat: 35.1, lon: 119.4, type: 'FIX', region: 'CN' },
  { ident: 'TOLMU', lat: 37.1, lon: 118.3, type: 'FIX', region: 'CN' },
  { ident: 'VIDOK', lat: 30.6, lon: 119.8, type: 'FIX', region: 'CN' },
  { ident: 'NIXAL', lat: 33.4, lon: 120.2, type: 'FIX', region: 'CN' },
];

function gridIdent(index: number): string {
  const first = String.fromCharCode(65 + Math.floor(index / 26));
  const second = String.fromCharCode(65 + (index % 26));
  return `WP${first}${second}`;
}

for (let index = 0; index < 80; index += 1) {
  const row = Math.floor(index / 10);
  const col = index % 10;
  MOCK_WAYPOINTS.push({
    ident: gridIdent(index),
    lat: Number((20 + row * 3.2).toFixed(1)),
    lon: Number((82 + col * 5.1).toFixed(1)),
    type: 'FIX',
    region: 'CN',
  });
}

export const MOCK_AIRWAYS: AirwayDetail[] = [
  {
    id: 'aw_1',
    designator: 'A593',
    type: 'RNAV',
    lowerFt: 4000,
    upperFt: 45000,
    segments: [
      { seq: 1, fromIdent: 'ZSPD', toIdent: 'PUD', distanceNm: 37.78, routeType: 'RNAV' },
      { seq: 2, fromIdent: 'PUD', toIdent: 'ZBAA', distanceNm: 557.88, routeType: 'RNAV' },
    ],
  },
  {
    id: 'aw_2',
    designator: 'A461',
    type: 'RNAV',
    lowerFt: 4000,
    upperFt: 41000,
    segments: [
      { seq: 1, fromIdent: 'ZGGG', toIdent: 'BEMTA', distanceNm: 182.5, routeType: 'RNAV' },
      { seq: 2, fromIdent: 'BEMTA', toIdent: 'ZBAD', distanceNm: 1050.2, routeType: 'RNAV' },
    ],
  },
  {
    id: 'aw_3',
    designator: 'A599',
    type: 'RNAV',
    lowerFt: 3900,
    upperFt: 45000,
    segments: [
      { seq: 1, fromIdent: 'ZSHC', toIdent: 'GYA', distanceNm: 268.4, routeType: 'RNAV' },
      { seq: 2, fromIdent: 'GYA', toIdent: 'ZGGG', distanceNm: 342.6, routeType: 'RNAV' },
    ],
  },
  {
    id: 'aw_4',
    designator: 'A101',
    type: 'RNAV',
    lowerFt: 4000,
    upperFt: 45000,
    segments: [
      { seq: 1, fromIdent: 'WPAA', toIdent: 'WPAB', distanceNm: 186.18, routeType: 'RNAV' },
      { seq: 2, fromIdent: 'WPAB', toIdent: 'WPAC', distanceNm: 186.18, routeType: 'RNAV' },
      { seq: 3, fromIdent: 'WPAC', toIdent: 'WPAD', distanceNm: 186.18, routeType: 'RNAV' },
      { seq: 4, fromIdent: 'WPAD', toIdent: 'WPAE', distanceNm: 186.18, routeType: 'RNAV' },
    ],
  },
  {
    id: 'aw_5',
    designator: 'A102',
    type: 'RNAV',
    lowerFt: 4000,
    upperFt: 45000,
    segments: [
      { seq: 1, fromIdent: 'WPAR', toIdent: 'WPAS', distanceNm: 184.47, routeType: 'RNAV' },
      { seq: 2, fromIdent: 'WPAS', toIdent: 'WPAT', distanceNm: 184.47, routeType: 'RNAV' },
      { seq: 3, fromIdent: 'WPAT', toIdent: 'WPAU', distanceNm: 184.47, routeType: 'RNAV' },
    ],
  },
  {
    id: 'aw_6',
    designator: 'A103',
    type: 'RNAV',
    lowerFt: 4000,
    upperFt: 45000,
    segments: [
      { seq: 1, fromIdent: 'WPBI', toIdent: 'WPBJ', distanceNm: 182.65, routeType: 'RNAV' },
      { seq: 2, fromIdent: 'WPBJ', toIdent: 'WPBK', distanceNm: 182.65, routeType: 'RNAV' },
      { seq: 3, fromIdent: 'WPBK', toIdent: 'WPBL', distanceNm: 182.65, routeType: 'RNAV' },
    ],
  },
];
