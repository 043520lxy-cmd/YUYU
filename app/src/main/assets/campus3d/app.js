import * as THREE from './vendor/three.module.min.js';

const GEOJSON_URL = '../xinyu_campus.geojson';
const METERS_PER_DEG_LAT = 111320.0;

// 模拟城市（SimCity BuildIt）× 新余学院实景建筑配色
const CATEGORY_COLORS = {
  day: {
    teaching: { roof: 0xD9D4C8, wall: 0xF5F1EA, accent: 0x2F74D0 },
    dorm:     { roof: 0xB3564B, wall: 0xF6F0E6, accent: 0x7C5CC4 },
    dining:   { roof: 0xC86442, wall: 0xF8ECE0, accent: 0xE07A22 },
    sports:   { roof: 0xE2EBF3, wall: 0xEDF2F7, accent: 0x259A62 },
    service:  { roof: 0x9A4238, wall: 0xF2EDE5, accent: 0x248F99 },
    water:    { roof: 0x35A9DE, wall: 0x2A94C8, accent: 0x2482C7 },
    gate:     { roof: 0xB34B3E, wall: 0xF4EEE4, accent: 0xCF4C38 },
    parking:  { roof: 0xC6CFD9, wall: 0xB2BCC8, accent: 0x4E7299 },
    green:    { roof: 0xA8D48E, wall: 0x8EC275, accent: 0x4B964E },
  },
  sunset: {
    teaching: { roof: 0xCBBBA8, wall: 0xF2E5D8, accent: 0x4A8CE8 },
    dorm:     { roof: 0xAC5147, wall: 0xF5E7DA, accent: 0x9A7AE0 },
    dining:   { roof: 0xC4603E, wall: 0xF7E3D2, accent: 0xF2943B },
    sports:   { roof: 0xDCE1EA, wall: 0xE8E3DE, accent: 0x38B376 },
    service:  { roof: 0x913D35, wall: 0xECE1D7, accent: 0x3BAAB5 },
    water:    { roof: 0x3E8BB8, wall: 0x2E749E, accent: 0x4EA2DB },
    gate:     { roof: 0xB0483A, wall: 0xF2E4D6, accent: 0xE6614A },
    parking:  { roof: 0xA9AEBA, wall: 0x949AA8, accent: 0x5C83B0 },
    green:    { roof: 0x8DB874, wall: 0x76A160, accent: 0x59A85B },
  },
  night: {
    teaching: { roof: 0x3D4657, wall: 0x38455C, accent: 0x62A4FF },
    dorm:     { roof: 0x52313A, wall: 0x3B4159, accent: 0xB292FF },
    dining:   { roof: 0x5D352B, wall: 0x463E44, accent: 0xF5AE52 },
    sports:   { roof: 0x33475C, wall: 0x2A3B4D, accent: 0x52CF8E },
    service:  { roof: 0x482E35, wall: 0x364459, accent: 0x5CCAD9 },
    water:    { roof: 0x15446B, wall: 0x103556, accent: 0x4399E3 },
    gate:     { roof: 0x62312E, wall: 0x3F4657, accent: 0xFF8370 },
    parking:  { roof: 0x222D3B, wall: 0x1A232E, accent: 0x5E8CC2 },
    green:    { roof: 0x1E4229, wall: 0x15311E, accent: 0x56B870 },
  },
};

// 模拟城市分层道路样式：
// 关键层次：人行步道/铺砖路/台阶(order 10~14) → 机动车道浅石材人行道边缘(order 14, 与步道同色自然融合) → 深灰沥青车行道(order 15~16) → 标线斑马线(order 17)
const ROAD_STYLE = {
  footway:       { width: 3.6,  y: 0.112, edgeOrder: 10, fillOrder: 11, dayFill: 0xE5E0D5, dayEdge: 0xB3ACA0, sunsetFill: 0xDAC9B5, sunsetEdge: 0x9C8A7A, nightFill: 0x414752, nightEdge: 0x2B303A },
  brick_footway: { width: 4.4,  y: 0.116, edgeOrder: 10, fillOrder: 12, dayFill: 0xB8624B, dayEdge: 0xDFD7C8, sunsetFill: 0xB05B45, sunsetEdge: 0xCFC0AE, nightFill: 0x5C382E, nightEdge: 0x3A2822 },
  stairs:        { width: 3.8,  y: 0.120, edgeOrder: 10, fillOrder: 13, dayFill: 0xE2DBD0, dayEdge: 0xA29B8F, sunsetFill: 0xD7C7B4, sunsetEdge: 0x948373, nightFill: 0x494E58, nightEdge: 0x2F333B },
  outer:         { width: 13.5, y: 0.124, edgeOrder: 14, fillOrder: 15, dayFill: 0x4F5B6B, dayEdge: 0xE5E0D5, sunsetFill: 0x525768, sunsetEdge: 0xDAC9B5, nightFill: 0x232D3D, nightEdge: 0x414752 },
  secondary:     { width: 5.8,  y: 0.128, edgeOrder: 14, fillOrder: 15, dayFill: 0x5E6B7D, dayEdge: 0xE5E0D5, sunsetFill: 0x606678, sunsetEdge: 0xDAC9B5, nightFill: 0x293649, nightEdge: 0x414752 },
  primary:       { width: 9.0,  y: 0.136, edgeOrder: 14, fillOrder: 16, dayFill: 0x495465, dayEdge: 0xE5E0D5, sunsetFill: 0x4D5364, sunsetEdge: 0xDAC9B5, nightFill: 0x2E3D52, nightEdge: 0x414752 },
};

const state = {
  lightingMode: 'day', // 'day' | 'sunset' | 'night'
  dark: false,
  immersiveMode: false,
  showLabels: true,
  tourMode: 'none', // 'none' | 'orbit' | 'drone_tour' | 'timelapse' | 'shuttle_chase'
  selectedCategory: null,
  selectedFeatureId: null,
  todayCourseIds: new Set(),
  userLoc: null,
  routeWaypoints: null,
  routeAlongRoad: false,
  origin: null,
  campusCenter: { x: 0, z: 0 },
  campusSize: { width: 940, depth: 1200 },
  features: [],
  featureMap: new Map(),
  buildingMeshes: [],
  structureMeshes: [],
  roadMaterials: {},
  labelEntries: [],
  sortedLabelEntries: [],
  roadLabelEntries: [],
  labelsOrderDirty: true,
  labelsFrameDirty: true,
  cameraAnim: null,
  ready: false,
};

const host = document.getElementById('canvas-host');
const labelsLayer = document.getElementById('labels-layer');

// ---------------- 渲染器与场景初始化（移动端 60fps 配置） ----------------
const renderer = new THREE.WebGLRenderer({
  antialias: true,
  powerPreference: 'high-performance',
  alpha: false,
});
renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.75));
renderer.setSize(window.innerWidth, window.innerHeight);
renderer.shadowMap.enabled = true;
renderer.shadowMap.type = THREE.PCFSoftShadowMap;
// 静态烘焙阴影：仅加载完成与切换昼夜时重算 1 次，平时零阴影 GPU 耗时
renderer.shadowMap.autoUpdate = false;
renderer.toneMapping = THREE.ACESFilmicToneMapping;
renderer.toneMappingExposure = 1.12;
host.appendChild(renderer.domElement);

const scene = new THREE.Scene();
const camera = new THREE.PerspectiveCamera(42, window.innerWidth / window.innerHeight, 10, 6800);

// ---------------- 程序化天空环境反光贴图（PMREM） ----------------
function createSkyEnvMap(topHex, midHex, botHex, sunGlow) {
  const c = document.createElement('canvas');
  c.width = 256;
  c.height = 128;
  const ctx = c.getContext('2d');
  const g = ctx.createLinearGradient(0, 0, 0, 128);
  g.addColorStop(0.0, topHex);
  g.addColorStop(0.52, midHex);
  g.addColorStop(1.0, botHex);
  ctx.fillStyle = g;
  ctx.fillRect(0, 0, 256, 128);
  if (sunGlow) {
    const sg = ctx.createRadialGradient(184, 34, 2, 184, 34, 28);
    sg.addColorStop(0, sunGlow);
    sg.addColorStop(1, 'rgba(255,255,255,0)');
    ctx.fillStyle = sg;
    ctx.fillRect(148, 2, 72, 66);
  }
  const tex = new THREE.CanvasTexture(c);
  tex.mapping = THREE.EquirectangularReflectionMapping;
  tex.colorSpace = THREE.SRGBColorSpace;
  const pmrem = new THREE.PMREMGenerator(renderer);
  const env = pmrem.fromEquirectangular(tex).texture;
  tex.dispose();
  pmrem.dispose();
  return env;
}

const envDay = createSkyEnvMap('#58A6F2', '#D8F0FF', '#92A889', 'rgba(255,252,235,0.95)');
const envSunset = createSkyEnvMap('#5D6BA6', '#F8A977', '#6E5F63', 'rgba(255,205,135,0.92)');
const envNight = createSkyEnvMap('#0C1B36', '#1D335B', '#141D2E', 'rgba(155,195,255,0.45)');

// ---------------- 高德风格 3D 地图相机控制器 ----------------
const MIN_RADIUS = 80;
const OVERVIEW_PHI = Math.PI / 3; // 仰角 30°
const MIN_PHI = 0.14;
const MAX_PHI = Math.PI * 0.44;
const TOUCH_DAMP = 0.46;
const IDLE_DAMP = 0.18;

const camRig = {
  target: new THREE.Vector3(0, 0, 25),
  goalTarget: new THREE.Vector3(0, 0, 25),
  radius: 1600,
  goalRadius: 1600,
  maxRadius: 3400,
  phi: OVERVIEW_PHI,
  goalPhi: OVERVIEW_PHI,
  theta: 0.08,
  goalTheta: 0.08,
  velX: 0,
  velZ: 0,
  interacting: false,
};

function computeOverviewRadius(phi = OVERVIEW_PHI) {
  const aspect = Math.max(camera.aspect, 0.35);
  const tanV = Math.tan(THREE.MathUtils.degToRad(camera.fov * 0.5));
  const tanH = tanV * aspect;
  const w = state.campusSize.width || 940;
  const d = state.campusSize.depth || 1200;
  const rWidth = (w * 0.57) / tanH;
  const rDepth = (d * 0.58 * Math.cos(phi) + d * 0.16 * Math.sin(phi)) / tanV;
  return Math.max(rWidth, rDepth, 920);
}

function updateCameraBoundsForViewport() {
  const ov = computeOverviewRadius(OVERVIEW_PHI);
  camRig.maxRadius = Math.max(2400, ov * 1.28);
  camera.far = Math.max(6800, camRig.maxRadius * 2.8);
  camera.updateProjectionMatrix();
  if (scene.fog && scene.fog.isFog) {
    scene.fog.near = ov * 1.65;
    scene.fog.far = ov * 4.2;
  }
  return ov;
}

function clampGoalTarget() {
  const c = state.campusCenter;
  const maxOffset = Math.max(state.campusSize.width, state.campusSize.depth) * 0.58;
  camRig.goalTarget.x = THREE.MathUtils.clamp(camRig.goalTarget.x, c.x - maxOffset, c.x + maxOffset);
  camRig.goalTarget.z = THREE.MathUtils.clamp(camRig.goalTarget.z, c.z - maxOffset, c.z + maxOffset);
  camRig.goalTarget.y = 0;
}

function syncCameraFromRig(immediate = false) {
  if (!camRig.interacting && (Math.abs(camRig.velX) > 0.04 || Math.abs(camRig.velZ) > 0.04)) {
    camRig.goalTarget.x += camRig.velX;
    camRig.goalTarget.z += camRig.velZ;
    camRig.velX *= 0.88;
    camRig.velZ *= 0.88;
  } else if (!camRig.interacting) {
    camRig.velX = 0;
    camRig.velZ = 0;
  }

  clampGoalTarget();
  camRig.goalRadius = THREE.MathUtils.clamp(camRig.goalRadius, MIN_RADIUS, camRig.maxRadius);
  camRig.goalPhi = THREE.MathUtils.clamp(camRig.goalPhi, MIN_PHI, MAX_PHI);

  const prevX = camera.position.x, prevY = camera.position.y, prevZ = camera.position.z;
  if (immediate) {
    camRig.target.copy(camRig.goalTarget);
    camRig.radius = camRig.goalRadius;
    camRig.phi = camRig.goalPhi;
    camRig.theta = camRig.goalTheta;
  } else {
    const damp = camRig.interacting ? TOUCH_DAMP : IDLE_DAMP;
    camRig.target.lerp(camRig.goalTarget, damp);
    camRig.radius += (camRig.goalRadius - camRig.radius) * damp;
    camRig.phi += (camRig.goalPhi - camRig.phi) * damp;
    camRig.theta += (camRig.goalTheta - camRig.theta) * damp;
  }

  const sinPhi = Math.sin(camRig.phi);
  camera.position.set(
    camRig.target.x + camRig.radius * sinPhi * Math.sin(camRig.theta),
    camRig.target.y + camRig.radius * Math.cos(camRig.phi),
    camRig.target.z + camRig.radius * sinPhi * Math.cos(camRig.theta)
  );
  camera.lookAt(camRig.target);

  if (
    immediate ||
    Math.abs(camera.position.x - prevX) > 0.05 ||
    Math.abs(camera.position.y - prevY) > 0.05 ||
    Math.abs(camera.position.z - prevZ) > 0.05
  ) {
    state.labelsFrameDirty = true;
  }
}

function panRigByScreenDelta(dx, dy, recordVelocity = false) {
  const h = Math.max(window.innerHeight, 1);
  const pxToWorld = (2 * camRig.goalRadius * Math.tan(THREE.MathUtils.degToRad(camera.fov * 0.5))) / h;
  const cosT = Math.cos(camRig.goalTheta);
  const sinT = Math.sin(camRig.goalTheta);
  const tiltComp = 1 / Math.max(0.36, Math.cos(camRig.goalPhi));

  const moveRight = -dx * pxToWorld;
  const moveForward = dy * pxToWorld * tiltComp;
  const worldDx = cosT * moveRight + (-sinT) * moveForward;
  const worldDz = (-sinT) * moveRight + (-cosT) * moveForward;
  camRig.goalTarget.x += worldDx;
  camRig.goalTarget.z += worldDz;
  clampGoalTarget();
  if (recordVelocity) {
    camRig.velX = camRig.velX * 0.45 + worldDx * 0.55;
    camRig.velZ = camRig.velZ * 0.45 + worldDz * 0.55;
  }
}

const controls = {
  get target() { return camRig.target; },
  update() { syncCameraFromRig(false); },
};

syncCameraFromRig(true);

// ---------------- 模拟城市风格灯光系统 ----------------
const hemiLight = new THREE.HemisphereLight(0xD8F0FF, 0x8BA67D, 0.90);
scene.add(hemiLight);

const sunLight = new THREE.DirectionalLight(0xFFF1D6, 1.72);
sunLight.position.set(420, 620, 340);
sunLight.castShadow = true;
sunLight.shadow.mapSize.width = 2048;
sunLight.shadow.mapSize.height = 2048;
sunLight.shadow.camera.near = 100;
sunLight.shadow.camera.far = 2200;
const shadowSpan = 780;
sunLight.shadow.camera.left = -shadowSpan;
sunLight.shadow.camera.right = shadowSpan;
sunLight.shadow.camera.top = shadowSpan;
sunLight.shadow.camera.bottom = -shadowSpan;
sunLight.shadow.bias = -0.00045;
sunLight.shadow.normalBias = 0.25;
scene.add(sunLight);

const fillLight = new THREE.DirectionalLight(0x9EC8FF, 0.38);
fillLight.position.set(-420, 260, -320);
scene.add(fillLight);

// 无限远沙盘底座
const worldGroundMat = new THREE.MeshStandardMaterial({
  color: 0xD2DFC8,
  roughness: 0.95,
  metalness: 0.0,
});
const worldGround = new THREE.Mesh(new THREE.PlaneGeometry(8000, 8000), worldGroundMat);
worldGround.rotation.x = -Math.PI / 2;
worldGround.position.y = -0.85;
worldGround.receiveShadow = true;
scene.add(worldGround);

const campusGroup = new THREE.Group();
scene.add(campusGroup);

let campusGroundMat = null;
let campusBorderMat = null;
const waterMeshes = [];
let treeCanopyMat = null;
let treeTrunkMat = null;
let shrubMat = null;
let flowerBloomMat = null;
let flowerCurbMat = null;
let stairStepBarMat = null;
let roadDashMat = null;
let crosswalkMat = null;
let lampBulbMat = null;
let floodBulbMat = null;
let clockFaceMat = null;
let roofPenthouseBodyMat = null;
let roofPenthouseCapMat = null;
let solarPanelMat = null;
let acUnitMat = null;
const greenZoneMaterials = {};

// 批处理装饰收集器（所有 InstancedMesh 均设 frustumCulled = false，绝不因平移丢失渲染）
const penthouseProps = [];
const solarProps = [];
const acProps = [];
const lampSpots = [];
const floodLightSpots = [];
const roadDashMarks = [];
const crosswalkStripes = [];
const trafficRoadPaths = [];
const carsGroup = new THREE.Group();
scene.add(carsGroup);
const campusCars = [];

// 动态指示器
const selectionRingGroup = new THREE.Group();
selectionRingGroup.visible = false;
scene.add(selectionRingGroup);
const selectionRingMat = new THREE.MeshBasicMaterial({
  color: 0x174B8E,
  transparent: true,
  opacity: 0.85,
  side: THREE.DoubleSide,
  depthWrite: false,
  polygonOffset: true,
  polygonOffsetFactor: -4,
  polygonOffsetUnits: -4,
});
const selectionRingMesh = new THREE.Mesh(new THREE.RingGeometry(10, 13.5, 40), selectionRingMat);
selectionRingMesh.rotation.x = -Math.PI / 2;
selectionRingMesh.position.y = 0.55;
selectionRingMesh.renderOrder = 22;
selectionRingGroup.add(selectionRingMesh);

// 实时定位 3D 指示器
const userMarkerGroup = new THREE.Group();
userMarkerGroup.visible = false;
scene.add(userMarkerGroup);

const userPulseMat = new THREE.MeshBasicMaterial({
  color: 0x1976F3,
  transparent: true,
  opacity: 0.35,
  side: THREE.DoubleSide,
  depthWrite: false,
  polygonOffset: true,
  polygonOffsetFactor: -4,
  polygonOffsetUnits: -4,
});
const userPulseRing = new THREE.Mesh(new THREE.RingGeometry(4.5, 11.5, 36), userPulseMat);
userPulseRing.rotation.x = -Math.PI / 2;
userPulseRing.position.y = 0.65;
userPulseRing.renderOrder = 24;
userMarkerGroup.add(userPulseRing);

const userConeShape = new THREE.CircleGeometry(30, 28, -Math.PI * 0.16, Math.PI * 0.32);
const userConeMat = new THREE.MeshBasicMaterial({
  color: 0x2B86FF,
  transparent: true,
  opacity: 0.28,
  side: THREE.DoubleSide,
  depthWrite: false,
  polygonOffset: true,
  polygonOffsetFactor: -4,
  polygonOffsetUnits: -4,
});
const userCone = new THREE.Mesh(userConeShape, userConeMat);
userCone.rotation.x = -Math.PI / 2;
userCone.position.y = 0.62;
userCone.renderOrder = 23;
userMarkerGroup.add(userCone);

const userOrbRim = new THREE.Mesh(
  new THREE.CylinderGeometry(5.8, 5.8, 1.4, 24),
  new THREE.MeshBasicMaterial({ color: 0xFFFFFF })
);
userOrbRim.position.y = 1.8;
userMarkerGroup.add(userOrbRim);

const userOrbCoreMat = new THREE.MeshStandardMaterial({
  color: 0x1976F3,
  emissive: 0x1976F3,
  emissiveIntensity: 0.45,
  roughness: 0.25,
});
const userOrbCore = new THREE.Mesh(new THREE.SphereGeometry(4.6, 20, 20), userOrbCoreMat);
userOrbCore.position.y = 4.6;
userMarkerGroup.add(userOrbCore);

let routeGroup = new THREE.Group();
scene.add(routeGroup);
let routeCurveObj = null;
let routeRunnerOrb = null;

const coursePinsGroup = new THREE.Group();
scene.add(coursePinsGroup);

const surveyOverlayGroup = new THREE.Group();
scene.add(surveyOverlayGroup);

// ---------------- 基于实景照片的程序化 PBR 纹理库 ----------------
function makeSeededRand(seedInit) {
  let s = seedInit >>> 0;
  return () => {
    s = (s * 1664525 + 1013904223) >>> 0;
    return s / 4294967296;
  };
}

function wrapFacadeTextures(cCol, cRgh, cEmi) {
  const mk = (cv, isColor) => {
    const t = new THREE.CanvasTexture(cv);
    t.wrapS = THREE.RepeatWrapping;
    t.wrapT = THREE.ClampToEdgeWrapping;
    t.anisotropy = 4;
    if (isColor) t.colorSpace = THREE.SRGBColorSpace;
    return t;
  };
  return {
    map: mk(cCol, true),
    roughnessMap: mk(cRgh, false),
    emissiveMap: mk(cEmi, true),
  };
}

// 1. 教学主楼群立面（实景：米白浅石砖墙 + 标志性细长竖条窗列 + 夜间暖黄竖窗灯）
function createMainTeachingFacadePack() {
  const rGen = makeSeededRand(1001);
  const W = 256, H = 256;
  const cCol = document.createElement('canvas'); cCol.width = W; cCol.height = H;
  const cRgh = document.createElement('canvas'); cRgh.width = W; cRgh.height = H;
  const cEmi = document.createElement('canvas'); cEmi.width = W; cEmi.height = H;
  const ctx = cCol.getContext('2d'), rtx = cRgh.getContext('2d'), etx = cEmi.getContext('2d');

  ctx.fillStyle = '#E6E1D6'; ctx.fillRect(0, 0, W, H);
  rtx.fillStyle = 'rgb(225,225,225)'; rtx.fillRect(0, 0, W, H);
  etx.fillStyle = '#000000'; etx.fillRect(0, 0, W, H);

  // 浅石砖细横纹
  for (let y = 0; y < H; y += 5) {
    ctx.fillStyle = y % 10 === 0 ? 'rgba(255,255,255,0.06)' : 'rgba(60,55,45,0.035)';
    ctx.fillRect(0, y, W, 2);
  }
  // 顶部浅石材压顶
  ctx.fillStyle = '#D5CFC2'; ctx.fillRect(0, 0, W, 8);

  // 底层深色落地窗柱廊
  ctx.fillStyle = '#333C4A'; ctx.fillRect(0, H - 36, W, 32);
  for (let x = 0; x < W; x += 24) {
    ctx.fillStyle = '#DFD9CC'; ctx.fillRect(x, H - 38, 6, 36);
  }
  etx.fillStyle = '#FFE2A3';
  for (let x = 7; x < W; x += 24) {
    if (rGen() > 0.35) etx.fillRect(x, H - 34, 15, 28);
  }

  // 上方 5 层标志性紧密竖条窄窗（主A/B/C/D 实景核心特征！）
  const rows = 5, cols = 12;
  const topY = 12, bodyH = H - 52;
  const rowH = bodyH / rows, colW = W / cols;
  for (let r = 0; r < rows; r++) {
    const y0 = topY + r * rowH;
    for (let c = 0; c < cols; c++) {
      const x0 = c * colW;
      const wx = x0 + colW * 0.24;
      const wy = y0 + rowH * 0.12;
      const ww = colW * 0.52;
      const wh = rowH * 0.74;

      const wg = ctx.createLinearGradient(wx, wy, wx, wy + wh);
      wg.addColorStop(0, '#3C546E');
      wg.addColorStop(1, '#202E3F');
      ctx.fillStyle = wg;
      ctx.fillRect(wx, wy, ww, wh);
      // 细窗框反光
      ctx.fillStyle = 'rgba(255,255,255,0.22)';
      ctx.fillRect(wx + 1, wy + 1, ww * 0.42, wh - 2);
      rtx.fillStyle = 'rgb(28,28,28)';
      rtx.fillRect(wx, wy, ww, wh);

      if (rGen() > 0.46) {
        etx.fillStyle = rGen() > 0.7 ? '#FFEAB0' : '#FFD275';
        etx.fillRect(wx + 1, wy + 1, ww - 2, wh - 2);
      }
    }
  }
  return wrapFacadeTextures(cCol, cRgh, cEmi);
}

// 2. 理科楼/文科楼红砖学院立面（实景：满墙深红砖 + 顶部米白女儿墙 + 米白窗楣 + 宽教室窗 + 竖向玻璃楼梯间）
function createRedBrickAcademicPack() {
  const rGen = makeSeededRand(2002);
  const W = 256, H = 256;
  const cCol = document.createElement('canvas'); cCol.width = W; cCol.height = H;
  const cRgh = document.createElement('canvas'); cRgh.width = W; cRgh.height = H;
  const cEmi = document.createElement('canvas'); cEmi.width = W; cEmi.height = H;
  const ctx = cCol.getContext('2d'), rtx = cRgh.getContext('2d'), etx = cEmi.getContext('2d');

  // 实景标志深砖红墙体
  ctx.fillStyle = '#993F32'; ctx.fillRect(0, 0, W, H);
  rtx.fillStyle = 'rgb(228,228,228)'; rtx.fillRect(0, 0, W, H);
  etx.fillStyle = '#000000'; etx.fillRect(0, 0, W, H);

  // 细腻红砖横缝纹理
  for (let y = 16; y < H; y += 5) {
    ctx.fillStyle = y % 10 === 0 ? 'rgba(255,220,200,0.06)' : 'rgba(40,12,8,0.07)';
    ctx.fillRect(0, y, W, 1.5);
  }

  // 顶部醒目米白色石材女儿墙压顶（理A/理B/理C 实景标志！）
  ctx.fillStyle = '#E8E1CE'; ctx.fillRect(0, 0, W, 15);
  ctx.fillStyle = 'rgba(0,0,0,0.16)'; ctx.fillRect(0, 15, W, 2);

  // 4 层大开间教室窗 + 每窗上方米白石材过梁 + 底部空调位
  const rows = 4, cols = 5;
  const topY = 22, bodyH = H - 28;
  const rowH = bodyH / rows, colW = W / cols;
  for (let r = 0; r < rows; r++) {
    const y0 = topY + r * rowH;
    for (let c = 0; c < cols; c++) {
      const x0 = c * colW;
      // 最右侧一列作为通高玻璃楼梯间（实景理B/理C标志）
      if (c === cols - 1) {
        const sx = x0 + colW * 0.22, sw = colW * 0.56;
        ctx.fillStyle = '#4B6B8A'; ctx.fillRect(sx, y0 + 2, sw, rowH - 3);
        ctx.fillStyle = 'rgba(255,255,255,0.28)'; ctx.fillRect(sx + 2, y0 + 4, sw * 0.4, rowH - 8);
        ctx.fillStyle = '#E6DFCE'; ctx.fillRect(sx - 2, y0, sw + 4, 4);
        rtx.fillStyle = 'rgb(26,26,26)'; rtx.fillRect(sx, y0 + 2, sw, rowH - 3);
        etx.fillStyle = '#FFDF99'; etx.fillRect(sx + 2, y0 + 5, sw - 4, rowH - 10);
        continue;
      }

      const wx = x0 + colW * 0.10, ww = colW * 0.80;
      const wy = y0 + rowH * 0.16, wh = rowH * 0.58;
      // 窗上方米白过梁（实景理C极其醒目！）
      ctx.fillStyle = '#E6DFCE';
      ctx.fillRect(wx - 1, wy - 5, ww + 2, 5);

      const wg = ctx.createLinearGradient(wx, wy, wx, wy + wh);
      wg.addColorStop(0, '#55799B');
      wg.addColorStop(1, '#2D3F54');
      ctx.fillStyle = wg;
      ctx.fillRect(wx, wy, ww, wh);

      // 窗帘/玻璃高光 & 竖框
      ctx.fillStyle = 'rgba(255,255,255,0.24)';
      ctx.fillRect(wx + 2, wy + 2, ww * 0.35, wh - 4);
      ctx.strokeStyle = '#333C46'; ctx.lineWidth = 1.4;
      ctx.strokeRect(wx, wy, ww, wh);
      ctx.beginPath();
      ctx.moveTo(wx + ww * 0.33, wy); ctx.lineTo(wx + ww * 0.33, wy + wh);
      ctx.moveTo(wx + ww * 0.67, wy); ctx.lineTo(wx + ww * 0.67, wy + wh);
      ctx.stroke();

      rtx.fillStyle = 'rgb(30,30,30)';
      rtx.fillRect(wx + 1, wy + 1, ww - 2, wh - 2);

      // 窗台下方小空调外机点缀
      if (r < 3 && (r + c) % 2 === 0) {
        ctx.fillStyle = '#EDEAE2';
        ctx.fillRect(wx + ww * 0.62, wy + wh + 2, 9, 7);
      }

      if (rGen() > 0.42) {
        etx.fillStyle = rGen() > 0.72 ? '#FFF0BA' : '#FFCF70';
        etx.fillRect(wx + 2, wy + 2, ww - 4, wh - 4);
      }
    }
  }
  return wrapFacadeTextures(cCol, cRgh, cEmi);
}

// 3. 图书馆专属红砖圆窗 + 玻璃幕墙立面（实景：深红砖 + 标志性一排白色圆形舷窗 + 大玻璃幕墙）
function createLibraryFacadePack() {
  const rGen = makeSeededRand(3003);
  const W = 256, H = 256;
  const cCol = document.createElement('canvas'); cCol.width = W; cCol.height = H;
  const cRgh = document.createElement('canvas'); cRgh.width = W; cRgh.height = H;
  const cEmi = document.createElement('canvas'); cEmi.width = W; cEmi.height = H;
  const ctx = cCol.getContext('2d'), rtx = cRgh.getContext('2d'), etx = cEmi.getContext('2d');

  ctx.fillStyle = '#8F382D'; ctx.fillRect(0, 0, W, H);
  rtx.fillStyle = 'rgb(225,225,225)'; rtx.fillRect(0, 0, W, H);
  etx.fillStyle = '#000000'; etx.fillRect(0, 0, W, H);

  ctx.fillStyle = '#752A22'; ctx.fillRect(0, 0, W, 10);

  // 左侧 60%：实景标志一排圆窗（上层）+ 方格采光窗（下层）
  for (let i = 0; i < 4; i++) {
    const cx = 24 + i * 36, cy = 44, rad = 11;
    ctx.fillStyle = '#5B8BB3';
    ctx.beginPath(); ctx.arc(cx, cy, rad, 0, Math.PI * 2); ctx.fill();
    ctx.strokeStyle = '#E8E1D5'; ctx.lineWidth = 2.2; ctx.stroke();
    ctx.beginPath();
    ctx.moveTo(cx - rad, cy); ctx.lineTo(cx + rad, cy);
    ctx.moveTo(cx, cy - rad); ctx.lineTo(cx, cy + rad);
    ctx.stroke();

    rtx.fillStyle = 'rgb(25,25,25)';
    rtx.beginPath(); rtx.arc(cx, cy, rad, 0, Math.PI * 2); rtx.fill();
    etx.fillStyle = '#FFE4A3';
    etx.beginPath(); etx.arc(cx, cy, rad - 2, 0, Math.PI * 2); etx.fill();
  }

  for (let r = 0; r < 4; r++) {
    for (let c = 0; c < 4; c++) {
      const wx = 14 + c * 36, wy = 78 + r * 42;
      ctx.fillStyle = '#406587'; ctx.fillRect(wx, wy, 24, 28);
      ctx.strokeStyle = '#752A22'; ctx.lineWidth = 1.5; ctx.strokeRect(wx, wy, 24, 28);
      rtx.fillStyle = 'rgb(28,28,28)'; rtx.fillRect(wx, wy, 24, 28);
      if (rGen() > 0.3) {
        etx.fillStyle = '#FFD980'; etx.fillRect(wx + 2, wy + 2, 20, 24);
      }
    }
  }

  // 右侧 40%：通高蓝色玻璃阅览室幕墙（实景右侧玻璃翼）
  const gx = 162, gw = 86;
  const gl = ctx.createLinearGradient(gx, 18, gx, H - 12);
  gl.addColorStop(0, '#629CC8');
  gl.addColorStop(1, '#2D5275');
  ctx.fillStyle = gl; ctx.fillRect(gx, 18, gw, H - 28);
  rtx.fillStyle = 'rgb(20,20,20)'; rtx.fillRect(gx, 18, gw, H - 28);
  etx.fillStyle = '#FFE3A0'; etx.fillRect(gx + 4, 26, gw - 8, H - 44);
  ctx.strokeStyle = 'rgba(235,244,252,0.55)'; ctx.lineWidth = 1.5;
  for (let y = 18; y <= H - 10; y += 34) {
    ctx.beginPath(); ctx.moveTo(gx, y); ctx.lineTo(gx + gw, y); ctx.stroke();
    etx.fillStyle = '#000000'; etx.fillRect(gx, y - 2, gw, 4);
  }
  for (let x = gx; x <= gx + gw; x += 22) {
    ctx.beginPath(); ctx.moveTo(x, 18); ctx.lineTo(x, H - 10); ctx.stroke();
  }

  return wrapFacadeTextures(cCol, cRgh, cEmi);
}

// 4. 通用模拟城市立面生成器（宿舍、食堂、入口、其他服务楼）
function createSimCityFacadePack(opts) {
  const {
    wallHex = '#FFFFFF',
    bandHex = '#DDD3C4',
    corniceHex = '#A84B40',
    winTopHex = '#4E7FA8',
    winGlowHex = '#FFCB6B',
    rows = 5,
    cols = 7,
    hasBalcony = false,
    hasAwning = false,
    awningHex = '#D9534F',
    seed = 101,
  } = opts;
  const rGen = makeSeededRand(seed);
  const W = 256, H = 256;
  const cCol = document.createElement('canvas'); cCol.width = W; cCol.height = H;
  const cRgh = document.createElement('canvas'); cRgh.width = W; cRgh.height = H;
  const cEmi = document.createElement('canvas'); cEmi.width = W; cEmi.height = H;
  const ctx = cCol.getContext('2d'), rtx = cRgh.getContext('2d'), etx = cEmi.getContext('2d');

  ctx.fillStyle = wallHex; ctx.fillRect(0, 0, W, H);
  rtx.fillStyle = 'rgb(225,225,225)'; rtx.fillRect(0, 0, W, H);
  etx.fillStyle = '#000000'; etx.fillRect(0, 0, W, H);

  for (let y = 0; y < H; y += 6) {
    ctx.fillStyle = y % 12 === 0 ? 'rgba(255,255,255,0.05)' : 'rgba(0,0,0,0.025)';
    ctx.fillRect(0, y, W, 2);
  }

  const topReserve = 10;
  const bottomReserve = hasAwning ? 46 : 0;
  const bodyH = H - topReserve - bottomReserve;
  const rowH = bodyH / rows;
  const colW = W / cols;

  for (let r = 0; r < rows; r++) {
    const y0 = topReserve + r * rowH;
    ctx.fillStyle = bandHex; ctx.fillRect(0, y0 + rowH - 5, W, 5);
    ctx.fillStyle = 'rgba(0,0,0,0.10)'; ctx.fillRect(0, y0 + rowH - 1, W, 1);

    for (let c = 0; c < cols; c++) {
      const x0 = c * colW;
      const padX = colW * 0.14;
      const winW = colW - padX * 2;
      const winH = rowH * 0.58;
      const wx = x0 + padX, wy = y0 + rowH * 0.15;

      if (hasBalcony) {
        ctx.fillStyle = 'rgba(28,38,54,0.22)';
        ctx.fillRect(wx - 2, wy - 2, winW + 4, winH + 6);
      }
      const wg = ctx.createLinearGradient(wx, wy, wx, wy + winH);
      wg.addColorStop(0, winTopHex);
      wg.addColorStop(1, '#263C56');
      ctx.fillStyle = wg;
      ctx.fillRect(wx, wy, winW, winH);

      ctx.fillStyle = 'rgba(255,255,255,0.28)';
      ctx.beginPath();
      ctx.moveTo(wx + 1, wy + 1);
      ctx.lineTo(wx + winW * 0.56, wy + 1);
      ctx.lineTo(wx + winW * 0.24, wy + winH - 1);
      ctx.lineTo(wx + 1, wy + winH - 1);
      ctx.closePath();
      ctx.fill();

      ctx.strokeStyle = 'rgba(255,255,255,0.9)'; ctx.lineWidth = 1.2;
      ctx.strokeRect(wx, wy, winW, winH);

      rtx.fillStyle = 'rgb(28,28,28)';
      rtx.fillRect(wx + 1, wy + 1, winW - 2, winH - 2);

      if (hasBalcony) {
        ctx.fillStyle = '#EAE4DA';
        ctx.fillRect(wx - 2, wy + winH - 4, winW + 4, 5);
      }
      const roll = rGen();
      if (roll > 0.36) {
        etx.fillStyle = roll > 0.74 ? '#FFE7A3' : winGlowHex;
        etx.fillRect(wx + 1, wy + 1, winW - 2, winH - 2);
      }
    }
  }

  if (hasAwning) {
    const ay = H - bottomReserve;
    for (let x = 0; x < W; x += 16) {
      ctx.fillStyle = (x / 16) % 2 === 0 ? awningHex : '#FFF8EC';
      ctx.fillRect(x, ay, 16, 13);
    }
    ctx.fillStyle = 'rgba(0,0,0,0.22)'; ctx.fillRect(0, ay + 13, W, 3);
    ctx.fillStyle = '#3A5573'; ctx.fillRect(6, ay + 18, W - 12, bottomReserve - 22);
    rtx.fillStyle = 'rgb(30,30,30)'; rtx.fillRect(6, ay + 18, W - 12, bottomReserve - 22);
    etx.fillStyle = '#FFE099'; etx.fillRect(8, ay + 19, W - 16, bottomReserve - 24);
  }

  ctx.fillStyle = corniceHex; ctx.fillRect(0, 0, W, topReserve);
  return wrapFacadeTextures(cCol, cRgh, cEmi);
}

// 5. 钟楼深红砖三竖窗塔身纹理（实景：深红砖 + 居中 3 条通高米白格栅竖窗）
function createClockTowerShaftPack() {
  const W = 256, H = 256;
  const cCol = document.createElement('canvas'); cCol.width = W; cCol.height = H;
  const cRgh = document.createElement('canvas'); cRgh.width = W; cRgh.height = H;
  const cEmi = document.createElement('canvas'); cEmi.width = W; cEmi.height = H;
  const ctx = cCol.getContext('2d'), rtx = cRgh.getContext('2d'), etx = cEmi.getContext('2d');

  ctx.fillStyle = '#8E352A'; ctx.fillRect(0, 0, W, H);
  rtx.fillStyle = 'rgb(228,228,228)'; rtx.fillRect(0, 0, W, H);
  etx.fillStyle = '#000000'; etx.fillRect(0, 0, W, H);

  for (let y = 0; y < H; y += 6) {
    ctx.fillStyle = y % 12 === 0 ? 'rgba(255,215,195,0.06)' : 'rgba(35,10,8,0.08)';
    ctx.fillRect(0, y, W, 2);
  }

  // 三条居中竖向镂空长窗
  const xs = [86, 118, 150];
  for (const x of xs) {
    ctx.fillStyle = '#4B647D'; ctx.fillRect(x, 18, 20, H - 34);
    ctx.strokeStyle = '#D7C8B8'; ctx.lineWidth = 2; ctx.strokeRect(x, 18, 20, H - 34);
    rtx.fillStyle = 'rgb(30,30,30)'; rtx.fillRect(x, 18, 20, H - 34);
    etx.fillStyle = '#FFE099'; etx.fillRect(x + 2, 22, 16, H - 42);
    for (let y = 34; y < H - 22; y += 22) {
      ctx.fillStyle = '#8E352A'; ctx.fillRect(x - 1, y, 22, 4);
      etx.fillStyle = '#000000'; etx.fillRect(x - 1, y, 22, 4);
    }
  }
  return wrapFacadeTextures(cCol, cRgh, cEmi);
}

// 6. 空中连廊双层深钢架玻璃廊桥纹理（实景：主A-主B 黑钢架通透双层连廊）
function createSkywalkGlassTexture() {
  const c = document.createElement('canvas'); c.width = 256; c.height = 128;
  const ctx = c.getContext('2d');
  ctx.fillStyle = 'rgba(135, 188, 232, 0.52)'; ctx.fillRect(0, 0, 256, 128);
  // 双层横梁
  ctx.fillStyle = '#2B3542';
  ctx.fillRect(0, 0, 256, 12);
  ctx.fillRect(0, 58, 256, 14);
  ctx.fillRect(0, 114, 256, 14);
  // 细密深灰竖钢柱
  for (let x = 0; x < 256; x += 22) {
    ctx.fillRect(x, 0, 4, 128);
  }
  const tex = new THREE.CanvasTexture(c);
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.ClampToEdgeWrapping;
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

// 7. 1 楼架空层柱廊
function createPilotiPack() {
  const W = 256, H = 96;
  const cCol = document.createElement('canvas'); cCol.width = W; cCol.height = H;
  const cEmi = document.createElement('canvas'); cEmi.width = W; cEmi.height = H;
  const ctx = cCol.getContext('2d'), etx = cEmi.getContext('2d');

  ctx.fillStyle = '#4B4845'; ctx.fillRect(0, 0, W, H);
  etx.fillStyle = '#000000'; etx.fillRect(0, 0, W, H);
  etx.fillStyle = '#FFD584'; etx.fillRect(0, 14, W, 16);

  ctx.fillStyle = '#E3DACB'; ctx.fillRect(0, 0, W, 14);
  for (let x = 0; x < W; x += 32) {
    ctx.fillStyle = '#F2ECE1'; ctx.fillRect(x + 2, 12, 10, H - 12);
    ctx.fillStyle = 'rgba(0,0,0,0.22)'; ctx.fillRect(x + 12, 14, 4, H - 14);
    etx.fillStyle = '#000000'; etx.fillRect(x, 10, 14, H - 10);
  }
  const mk = (cv) => {
    const t = new THREE.CanvasTexture(cv);
    t.wrapS = THREE.RepeatWrapping; t.wrapT = THREE.ClampToEdgeWrapping;
    t.colorSpace = THREE.SRGBColorSpace;
    return t;
  };
  return { map: mk(cCol), emissiveMap: mk(cEmi) };
}

// 8. 钟楼表盘纹理（深红砖框 + 醒目白底黑刻度大圆钟，实景同款）
function createClockFaceTexture() {
  const c = document.createElement('canvas'); c.width = 256; c.height = 256;
  const ctx = c.getContext('2d');
  ctx.fillStyle = '#8E352A'; ctx.fillRect(0, 0, 256, 256);

  ctx.fillStyle = '#FFFDF7';
  ctx.beginPath(); ctx.arc(128, 128, 108, 0, Math.PI * 2); ctx.fill();
  ctx.strokeStyle = '#DDD5C8'; ctx.lineWidth = 8; ctx.stroke();

  for (let i = 0; i < 12; i++) {
    const a = (i / 12) * Math.PI * 2;
    const r0 = i % 3 === 0 ? 70 : 80;
    ctx.strokeStyle = '#1E293B';
    ctx.lineWidth = i % 3 === 0 ? 7 : 4;
    ctx.beginPath();
    ctx.moveTo(128 + Math.cos(a) * r0, 128 + Math.sin(a) * r0);
    ctx.lineTo(128 + Math.cos(a) * 98, 128 + Math.sin(a) * 98);
    ctx.stroke();
  }
  ctx.strokeStyle = '#1E293B'; ctx.lineCap = 'round';
  ctx.lineWidth = 9;
  ctx.beginPath(); ctx.moveTo(128, 128); ctx.lineTo(84, 96); ctx.stroke();
  ctx.lineWidth = 6;
  ctx.beginPath(); ctx.moveTo(128, 128); ctx.lineTo(182, 86); ctx.stroke();
  ctx.fillStyle = '#8E352A';
  ctx.beginPath(); ctx.arc(128, 128, 9, 0, Math.PI * 2); ctx.fill();

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

// 9. 铺砖平地 / 梦想广场 浅银灰石板方砖纹理（实景：理科楼连廊与主楼广场大块规整浅灰砖）
function createStonePlazaTexture(dark, repeatN = 4) {
  const c = document.createElement('canvas'); c.width = 256; c.height = 256;
  const ctx = c.getContext('2d');
  ctx.fillStyle = dark ? '#293240' : '#CBCBC5';
  ctx.fillRect(0, 0, 256, 256);

  const r = makeSeededRand(88);
  const bw = 32, bh = 32;
  for (let row = 0; row < 256 / bh; row++) {
    for (let col = 0; col < 256 / bw; col++) {
      const shade = (r() - 0.5) * 14;
      if (dark) {
        ctx.fillStyle = `rgb(${48 + shade}, ${56 + shade}, ${68 + shade})`;
      } else {
        ctx.fillStyle = `rgb(${214 + shade}, ${212 + shade}, ${205 + shade})`;
      }
      ctx.fillRect(col * bw + 1, row * bh + 1, bw - 2, bh - 2);
    }
  }
  const tex = new THREE.CanvasTexture(c);
  tex.wrapS = THREE.RepeatWrapping; tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(repeatN, repeatN);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createWaterBumpTexture() {
  const c = document.createElement('canvas'); c.width = 256; c.height = 256;
  const ctx = c.getContext('2d');
  const r = makeSeededRand(777);
  ctx.fillStyle = '#808080'; ctx.fillRect(0, 0, 256, 256);
  for (let i = 0; i < 340; i++) {
    const x = r() * 256, y = r() * 256, rad = 6 + r() * 18;
    const g = ctx.createRadialGradient(x, y, 0, x, y, rad);
    g.addColorStop(0, 'rgba(255,255,255,0.22)');
    g.addColorStop(1, 'rgba(128,128,128,0)');
    ctx.fillStyle = g;
    ctx.beginPath(); ctx.arc(x, y, rad, 0, Math.PI * 2); ctx.fill();
  }
  const tex = new THREE.CanvasTexture(c);
  tex.wrapS = THREE.RepeatWrapping; tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(6, 6);
  return tex;
}

function createParkingTexture(dark) {
  const canvas = document.createElement('canvas'); canvas.width = 256; canvas.height = 256;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = dark ? '#222D3B' : '#BAC4D0'; ctx.fillRect(0, 0, 256, 256);
  ctx.strokeStyle = dark ? 'rgba(210,225,245,0.28)' : 'rgba(255,255,255,0.88)';
  ctx.lineWidth = 3;
  for (let x = 28; x < 236; x += 34) {
    ctx.beginPath(); ctx.moveTo(x, 16); ctx.lineTo(x, 76); ctx.stroke();
    ctx.beginPath(); ctx.moveTo(x, 180); ctx.lineTo(x, 240); ctx.stroke();
  }
  ctx.fillStyle = dark ? 'rgba(90,150,235,0.72)' : 'rgba(27,92,168,0.86)';
  ctx.beginPath(); ctx.arc(128, 128, 28, 0, Math.PI * 2); ctx.fill();
  ctx.fillStyle = '#FFFFFF'; ctx.font = 'bold 34px sans-serif';
  ctx.textAlign = 'center'; ctx.textBaseline = 'middle'; ctx.fillText('P', 128, 130);
  const tex = new THREE.CanvasTexture(canvas); tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createFieldTexture(dark) {
  const canvas = document.createElement('canvas'); canvas.width = 256; canvas.height = 256;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = dark ? '#1E4029' : '#AED48E'; ctx.fillRect(0, 0, 256, 256);
  ctx.fillStyle = dark ? 'rgba(90,165,98,0.22)' : 'rgba(65,128,55,0.22)';
  for (let y = 12; y < 256; y += 22) ctx.fillRect(8, y, 240, 8);
  const tex = new THREE.CanvasTexture(canvas); tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function roundRect(ctx, x, y, w, h, r) {
  ctx.beginPath();
  ctx.moveTo(x + r, y); ctx.arcTo(x + w, y, x + w, y + h, r);
  ctx.arcTo(x + w, y + h, x, y + h, r); ctx.arcTo(x, y + h, x, y, r);
  ctx.arcTo(x, y, x + w, y, r); ctx.closePath();
}

function createStadiumTexture(dark) {
  const canvas = document.createElement('canvas'); canvas.width = 256; canvas.height = 512;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = dark ? '#1B4131' : '#9FD8A8'; ctx.fillRect(0, 0, 256, 512);
  ctx.fillStyle = dark ? '#8C3F37' : '#D45C49';
  roundRect(ctx, 18, 22, 220, 468, 108); ctx.fill();
  ctx.strokeStyle = 'rgba(255,255,255,0.48)'; ctx.lineWidth = 2;
  roundRect(ctx, 32, 36, 192, 440, 94); ctx.stroke();
  roundRect(ctx, 46, 50, 164, 412, 80); ctx.stroke();
  ctx.fillStyle = dark ? '#1D5E3F' : '#45AC63';
  roundRect(ctx, 56, 62, 144, 388, 70); ctx.fill();
  ctx.fillStyle = 'rgba(255,255,255,0.08)';
  for (let y = 90; y < 420; y += 36) ctx.fillRect(62, y, 132, 18);
  ctx.strokeStyle = 'rgba(255,255,255,0.85)'; ctx.lineWidth = 2.5;
  ctx.beginPath(); ctx.moveTo(64, 256); ctx.lineTo(192, 256); ctx.stroke();
  ctx.beginPath(); ctx.arc(128, 256, 26, 0, Math.PI * 2); ctx.stroke();
  const tex = new THREE.CanvasTexture(canvas); tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function drawSingleBasketballCourt(ctx, x, y, w, h, dark, horizontal = false) {
  const pad = Math.min(w, h) * 0.08;
  const cx = x + pad, cy = y + pad, cw = w - pad * 2, ch = h - pad * 2;
  ctx.fillStyle = dark ? '#214A75' : '#2E79B0'; ctx.fillRect(cx, cy, cw, ch);
  ctx.fillStyle = dark ? '#7A3B31' : '#DF7152';
  if (!horizontal) {
    const keyW = cw * 0.34, keyH = ch * 0.21;
    ctx.fillRect(cx + (cw - keyW) / 2, cy, keyW, keyH);
    ctx.fillRect(cx + (cw - keyW) / 2, cy + ch - keyH, keyW, keyH);
  } else {
    const keyW = cw * 0.21, keyH = ch * 0.34;
    ctx.fillRect(cx, cy + (ch - keyH) / 2, keyW, keyH);
    ctx.fillRect(cx + cw - keyW, cy + (ch - keyH) / 2, keyW, keyH);
  }
  ctx.strokeStyle = 'rgba(255,255,255,0.88)';
  ctx.lineWidth = Math.max(1.5, Math.min(cw, ch) * 0.022);
  ctx.strokeRect(cx, cy, cw, ch);
  const midX = cx + cw / 2, midY = cy + ch / 2;
  ctx.beginPath();
  if (!horizontal) { ctx.moveTo(cx, midY); ctx.lineTo(cx + cw, midY); }
  else { ctx.moveTo(midX, cy); ctx.lineTo(midX, cy + ch); }
  ctx.stroke();
  ctx.beginPath(); ctx.arc(midX, midY, Math.min(cw, ch) * 0.13, 0, Math.PI * 2); ctx.stroke();
  const r3 = Math.min(cw, ch) * 0.36;
  if (!horizontal) {
    ctx.beginPath(); ctx.arc(midX, cy + ch * 0.06, r3, 0.15 * Math.PI, 0.85 * Math.PI); ctx.stroke();
    ctx.beginPath(); ctx.arc(midX, cy + ch * 0.94, r3, 1.15 * Math.PI, 1.85 * Math.PI); ctx.stroke();
  } else {
    ctx.beginPath(); ctx.arc(cx + cw * 0.06, midY, r3, -0.35 * Math.PI, 0.35 * Math.PI); ctx.stroke();
    ctx.beginPath(); ctx.arc(cx + cw * 0.94, midY, r3, 0.65 * Math.PI, 1.35 * Math.PI); ctx.stroke();
  }
}

function drawSingleBadmintonCourt(ctx, x, y, w, h, dark) {
  const padX = w * 0.10, padY = h * 0.12;
  const cx = x + padX, cy = y + padY, cw = w - padX * 2, ch = h - padY * 2;
  ctx.fillStyle = dark ? '#18543F' : '#268E68'; ctx.fillRect(cx, cy, cw, ch);
  ctx.strokeStyle = 'rgba(255,255,255,0.88)'; ctx.lineWidth = Math.max(1.2, Math.min(cw, ch) * 0.026);
  ctx.strokeRect(cx, cy, cw, ch);
  ctx.beginPath();
  ctx.moveTo(cx + cw * 0.5, cy); ctx.lineTo(cx + cw * 0.5, cy + ch);
  ctx.moveTo(cx + cw * 0.32, cy); ctx.lineTo(cx + cw * 0.32, cy + ch);
  ctx.moveTo(cx + cw * 0.68, cy); ctx.lineTo(cx + cw * 0.68, cy + ch);
  ctx.moveTo(cx, cy + ch * 0.5); ctx.lineTo(cx + cw * 0.32, cy + ch * 0.5);
  ctx.moveTo(cx + cw * 0.68, cy + ch * 0.5); ctx.lineTo(cx + cw, cy + ch * 0.5);
  ctx.stroke();
}

function drawSingleTennisCourt(ctx, x, y, w, h, dark) {
  const padX = w * 0.09, padY = h * 0.08;
  const cx = x + padX, cy = y + padY, cw = w - padX * 2, ch = h - padY * 2;
  ctx.fillStyle = dark ? '#1D5646' : '#2D8572'; ctx.fillRect(cx, cy, cw, ch);
  ctx.strokeStyle = 'rgba(255,255,255,0.9)'; ctx.lineWidth = Math.max(1.4, cw * 0.024);
  ctx.strokeRect(cx, cy, cw, ch);
  const inset = cw * 0.13;
  ctx.beginPath();
  ctx.moveTo(cx + inset, cy); ctx.lineTo(cx + inset, cy + ch);
  ctx.moveTo(cx + cw - inset, cy); ctx.lineTo(cx + cw - inset, cy + ch);
  ctx.moveTo(cx, cy + ch * 0.5); ctx.lineTo(cx + cw, cy + ch * 0.5);
  ctx.moveTo(cx + inset, cy + ch * 0.23); ctx.lineTo(cx + cw - inset, cy + ch * 0.23);
  ctx.moveTo(cx + inset, cy + ch * 0.77); ctx.lineTo(cx + cw - inset, cy + ch * 0.77);
  ctx.moveTo(cx + cw * 0.5, cy + ch * 0.23); ctx.lineTo(cx + cw * 0.5, cy + ch * 0.77);
  ctx.stroke();
}

function createNorthComplexTexture(dark) {
  const canvas = document.createElement('canvas'); canvas.width = 1024; canvas.height = 1024;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = dark ? '#1A342B' : '#7BC09A'; ctx.fillRect(0, 0, 1024, 1024);
  const margin = 18, badW = 204, badH = (1024 - margin * 2) / 6;
  for (let r = 0; r < 6; r++) drawSingleBadmintonCourt(ctx, margin, margin + r * badH, badW - margin, badH, dark);
  ctx.fillStyle = dark ? '#273847' : '#DAE2DC'; ctx.fillRect(badW + 6, margin, 10, 1024 - margin * 2);
  const bStartX = badW + 24, bCols = 4, bRows = 2;
  const cellW = (1024 - bStartX - margin) / bCols, cellH = (1024 - margin * 2) / bRows;
  for (let c = 0; c < bCols; c++) for (let r = 0; r < bRows; r++) {
    drawSingleBasketballCourt(ctx, bStartX + c * cellW, margin + r * cellH, cellW, cellH, dark, false);
  }
  const tex = new THREE.CanvasTexture(canvas); tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createLitBasketballGridTexture(dark) {
  const canvas = document.createElement('canvas'); canvas.width = 1024; canvas.height = 1024;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = dark ? '#1B3652' : '#78A8D1'; ctx.fillRect(0, 0, 1024, 1024);
  const margin = 16, cols = 3, rows = 4;
  const cellW = (1024 - margin * 2) / cols, cellH = (1024 - margin * 2) / rows;
  for (let c = 0; c < cols; c++) for (let r = 0; r < rows; r++) {
    drawSingleBasketballCourt(ctx, margin + c * cellW, margin + r * cellH, cellW, cellH, dark, false);
  }
  const tex = new THREE.CanvasTexture(canvas); tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createTenTennisCourtsTexture(dark) {
  const canvas = document.createElement('canvas'); canvas.width = 1024; canvas.height = 512;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = dark ? '#163D30' : '#74BC98'; ctx.fillRect(0, 0, 1024, 512);
  const marginX = 14, marginY = 18, count = 10;
  const cellW = (1024 - marginX * 2) / count, cellH = 512 - marginY * 2;
  for (let i = 0; i < count; i++) drawSingleTennisCourt(ctx, marginX + i * cellW, marginY, cellW, cellH, dark);
  const tex = new THREE.CanvasTexture(canvas); tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

function createStairsTexture(dark) {
  const canvas = document.createElement('canvas'); canvas.width = 256; canvas.height = 256;
  const ctx = canvas.getContext('2d');
  ctx.fillStyle = dark ? '#3B424D' : '#E5DFD3'; ctx.fillRect(0, 0, 256, 256);
  const steps = 16, stepH = 256 / steps;
  for (let i = 0; i < steps; i++) {
    ctx.fillStyle = dark ? 'rgba(255,255,255,0.14)' : 'rgba(255,255,255,0.65)';
    ctx.fillRect(0, i * stepH, 256, 3);
    ctx.fillStyle = dark ? 'rgba(0,0,0,0.42)' : 'rgba(65,72,84,0.26)';
    ctx.fillRect(0, (i + 1) * stepH - 3, 256, 3);
  }
  const tex = new THREE.CanvasTexture(canvas); tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

// 预生成所有实景 PBR 材质贴图
const facadeMainTeachingPack = createMainTeachingFacadePack();
const facadeRedBrickPack = createRedBrickAcademicPack();
const facadeLibraryPack = createLibraryFacadePack();
const facadeClockShaftPack = createClockTowerShaftPack();
const facadeDormPack = createSimCityFacadePack({ rows: 6, cols: 8, hasBalcony: true, bandHex: '#DDD0BF', corniceHex: '#AD4D42', seed: 101 });
const facadeDiningPack = createSimCityFacadePack({ rows: 3, cols: 6, hasAwning: true, awningHex: '#D8544A', bandHex: '#DF956A', corniceHex: '#C45F3F', seed: 303 });
const facadeServicePack = createSimCityFacadePack({ rows: 4, cols: 6, hasBalcony: false, bandHex: '#C4776B', corniceHex: '#9C4642', seed: 404 });
const facadeEntrancePack = createSimCityFacadePack({ rows: 2, cols: 4, hasBalcony: false, bandHex: '#D9C8B6', corniceHex: '#B65A4B', seed: 505 });
const pilotiPack = createPilotiPack();
const skywalkGlassTex = createSkywalkGlassTexture();
const clockFaceTex = createClockFaceTexture();
const waterBumpTex = createWaterBumpTexture();
const stonePlazaDayTex = createStonePlazaTexture(false, 4);
const stonePlazaNightTex = createStonePlazaTexture(true, 4);
const dreamPlazaDayTex = createStonePlazaTexture(false, 8);
const dreamPlazaNightTex = createStonePlazaTexture(true, 8);
const parkingDayTex = createParkingTexture(false);
const parkingNightTex = createParkingTexture(true);
const fieldDayTex = createFieldTexture(false);
const fieldNightTex = createFieldTexture(true);
const stairsDayTex = createStairsTexture(false);
const stairsNightTex = createStairsTexture(true);
const stadiumDayTex = createStadiumTexture(false);
const stadiumNightTex = createStadiumTexture(true);
const northComplexDayTex = createNorthComplexTexture(false);
const northComplexNightTex = createNorthComplexTexture(true);
const litBasketDayTex = createLitBasketballGridTexture(false);
const litBasketNightTex = createLitBasketballGridTexture(true);
const tennisDayTex = createTenTennisCourtsTexture(false);
const tennisNightTex = createTenTennisCourtsTexture(true);

// ---------------- 地理投影与几何辅助 ----------------
function toLocal(lng, lat, origin) {
  const mPerLng = METERS_PER_DEG_LAT * Math.cos((origin.lat * Math.PI) / 180);
  return {
    x: (lng - origin.lng) * mPerLng,
    z: (origin.lat - lat) * METERS_PER_DEG_LAT,
  };
}

function pointInPoly(px, pz, pts) {
  let inside = false;
  for (let i = 0, j = pts.length - 1; i < pts.length; j = i++) {
    const xi = pts[i].x, zi = pts[i].z;
    const xj = pts[j].x, zj = pts[j].z;
    const hit = (zi > pz) !== (zj > pz) && px < ((xj - xi) * (pz - zi)) / (zj - zi || 1e-7) + xi;
    if (hit) inside = !inside;
  }
  return inside;
}

function distToSegment(px, pz, a, b) {
  const dx = b.x - a.x, dz = b.z - a.z;
  const lenSq = dx * dx + dz * dz;
  if (lenSq < 1e-5) return Math.hypot(px - a.x, pz - a.z);
  const t = Math.max(0, Math.min(1, ((px - a.x) * dx + (pz - a.z) * dz) / lenSq));
  return Math.hypot(px - (a.x + t * dx), pz - (a.z + t * dz));
}

function polygonCentroid(pts) {
  if (!pts.length) return { x: 0, z: 0 };
  let area2 = 0, cx = 0, cz = 0;
  for (let i = 0; i < pts.length; i++) {
    const a = pts[i], b = pts[(i + 1) % pts.length];
    const cross = a.x * b.z - b.x * a.z;
    area2 += cross;
    cx += (a.x + b.x) * cross;
    cz += (a.z + b.z) * cross;
  }
  if (Math.abs(area2) < 1e-4) {
    return {
      x: pts.reduce((s, p) => s + p.x, 0) / pts.length,
      z: pts.reduce((s, p) => s + p.z, 0) / pts.length,
    };
  }
  return { x: cx / (3 * area2), z: cz / (3 * area2) };
}

function dominantEdgeAngle(pts) {
  let bestLen = 0, bestAngle = 0;
  for (let i = 0; i < pts.length; i++) {
    const a = pts[i], b = pts[(i + 1) % pts.length];
    const len = Math.hypot(b.x - a.x, b.z - a.z);
    if (len > bestLen) { bestLen = len; bestAngle = Math.atan2(b.z - a.z, b.x - a.x); }
  }
  return bestAngle;
}

function makeShapeWithHoles(pts, holes = []) {
  const shape = new THREE.Shape();
  shape.moveTo(pts[0].x, -pts[0].z);
  for (let i = 1; i < pts.length; i++) shape.lineTo(pts[i].x, -pts[i].z);
  shape.closePath();

  for (const hPts of holes) {
    if (!hPts || hPts.length < 3) continue;
    const hole = new THREE.Path();
    hole.moveTo(hPts[0].x, -hPts[0].z);
    for (let i = 1; i < hPts.length; i++) hole.lineTo(hPts[i].x, -hPts[i].z);
    hole.closePath();
    shape.holes.push(hole);
  }
  return shape;
}

function normalizeTopUVs(geometry, minX, maxX, minZ, maxZ) {
  const pos = geometry.attributes.position;
  const uv = geometry.attributes.uv;
  const spanX = Math.max(maxX - minX, 1);
  const spanZ = Math.max(maxZ - minZ, 1);
  for (let i = 0; i < pos.count; i++) {
    const x = pos.getX(i);
    const z = -pos.getY(i);
    uv.setXY(i, (x - minX) / spanX, 1 - (z - minZ) / spanZ);
  }
  uv.needsUpdate = true;
}

function normalizeSideWallUVs(geometry, heightMeters, horizontalTile = 16) {
  const pos = geometry.attributes.position;
  const nrm = geometry.attributes.normal;
  const uv = geometry.attributes.uv;
  const invH = 1 / Math.max(heightMeters, 0.5);
  for (let i = 0; i < uv.count; i++) {
    if (Math.abs(nrm.getZ(i)) < 0.5) {
      const u = uv.getX(i) / horizontalTile;
      const v = THREE.MathUtils.clamp(pos.getZ(i) * invH, 0.002, 0.998);
      uv.setXY(i, u, v);
    }
  }
  uv.needsUpdate = true;
}

function cleanRing(ring, origin) {
  const pts = ring.map(([lng, lat]) => toLocal(lng, lat, origin));
  if (pts.length > 3) {
    const f = pts[0], l = pts[pts.length - 1];
    if (Math.hypot(f.x - l.x, f.z - l.z) < 0.01) pts.pop();
  }
  return pts;
}

function northHillHeight(x, z) {
  if (z > -380) return 0;
  const t = Math.min(1, (-380 - z) / 240);
  return t * t * 14 * (0.72 + 0.28 * Math.sin(x * 0.008));
}

// ---------------- 构建 3D 校园场景 ----------------
async function loadCampus() {
  const resp = await fetch(GEOJSON_URL);
  const geo = await resp.json();
  const rawFeatures = geo.features || [];

  const boundaryRaw = rawFeatures.find((f) => f.properties?.category === 'boundary');
  const originPts = boundaryRaw
    ? boundaryRaw.geometry.coordinates[0]
    : rawFeatures.flatMap((f) =>
        f.geometry.type === 'Polygon' ? f.geometry.coordinates[0] : f.geometry.coordinates
      );

  let minLat = Infinity, maxLat = -Infinity, minLng = Infinity, maxLng = -Infinity;
  for (const [lng, lat] of originPts) {
    if (lat < minLat) minLat = lat;
    if (lat > maxLat) maxLat = lat;
    if (lng < minLng) minLng = lng;
    if (lng > maxLng) maxLng = lng;
  }
  state.origin = { lat: (minLat + maxLat) / 2, lng: (minLng + maxLng) / 2 };

  for (const [level, cfg] of Object.entries(ROAD_STYLE)) {
    state.roadMaterials[level] = {
      fill: new THREE.MeshStandardMaterial({
        color: cfg.dayFill,
        roughness: 0.86,
        metalness: 0.02,
        transparent: true,
        opacity: 1.0,
        depthWrite: false,
        polygonOffset: true,
        polygonOffsetFactor: -2,
        polygonOffsetUnits: -2,
      }),
      edge: new THREE.MeshStandardMaterial({
        color: cfg.dayEdge,
        roughness: 0.92,
        metalness: 0.0,
        transparent: true,
        opacity: 1.0,
        depthWrite: false,
        polygonOffset: true,
        polygonOffsetFactor: -1,
        polygonOffsetUnits: -1,
      }),
    };
  }

  const obstaclePolys = [];
  const roadObstacles = [];
  const greenZones = [];
  const flowerBeds = [];
  const treeRows = [];
  const mainAxisFeats = {};
  const pendingMotorRoads = [];
  const pendingPedestrianRoads = [];

  const greenColors = {
    forest:       { day: 0x7EB86D, sunset: 0x6DA060, night: 0x162E22, order: 3, y: 0.04 },
    sparse_woods: { day: 0x91C67B, sunset: 0x7DAC6C, night: 0x1A3426, order: 3, y: 0.045 },
    lawn_shrubs:  { day: 0x9AD081, sunset: 0x85B272, night: 0x1D3B2B, order: 4, y: 0.05 },
    lawn:         { day: 0x94CC79, sunset: 0x82B26D, night: 0x1E402D, order: 4, y: 0.055 },
    flowerbed:    { day: 0x77C666, sunset: 0x69AD5C, night: 0x1F4931, order: 5, y: 0.09 },
  };
  for (const [k, cfg] of Object.entries(greenColors)) {
    greenZoneMaterials[k] = new THREE.MeshStandardMaterial({
      color: cfg.day,
      roughness: 0.92,
      metalness: 0.0,
      transparent: true,
      opacity: 1.0,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -1,
      polygonOffsetUnits: -1,
    });
    greenZoneMaterials[k].userData = cfg;
  }

  for (const raw of rawFeatures) {
    const props = raw.properties || {};
    const cat = props.category || 'service';
    const gtype = raw.geometry?.type;
    let pts = [];
    let holes = [];

    if (gtype === 'Polygon') {
      const rings = raw.geometry.coordinates || [];
      if (!rings.length) continue;
      pts = cleanRing(rings[0], state.origin);
      holes = rings.slice(1).map((r) => cleanRing(r, state.origin)).filter((r) => r.length >= 3);
    } else if (gtype === 'LineString') {
      pts = (raw.geometry.coordinates || []).map(([lng, lat]) => toLocal(lng, lat, state.origin));
    } else if (gtype === 'Point') {
      const [lng, lat] = raw.geometry.coordinates;
      pts = [toLocal(lng, lat, state.origin)];
    }
    if (!pts.length) continue;

    const minX = Math.min(...pts.map((p) => p.x));
    const maxX = Math.max(...pts.map((p) => p.x));
    const minZ = Math.min(...pts.map((p) => p.z));
    const maxZ = Math.max(...pts.map((p) => p.z));
    const center = gtype === 'Polygon'
      ? polygonCentroid(pts)
      : pts[Math.floor(pts.length / 2)];

    const feat = {
      id: props.id || props.name,
      name: props.name || '',
      shortName: props.shortName || props.name || '',
      category: cat,
      zone: props.zone || '',
      priority: props.priority ?? 2,
      height: typeof props.height === 'number' ? props.height : 16,
      baseHeight: typeof props.baseHeight === 'number' ? props.baseHeight : 0,
      subType: props.subType || '',
      roadLevel: props.roadLevel || 'secondary',
      stiltedGround: !!props.stiltedGround,
      showLabel: props.showLabel !== false,
      geometryType: gtype,
      pts,
      holes,
      center,
      minX, maxX, minZ, maxZ,
      angle: gtype === 'Polygon' ? dominantEdgeAngle(pts) : 0,
      meshes: [],
    };

    if (cat === 'boundary') {
      state.campusCenter = { x: (minX + maxX) / 2, z: (minZ + maxZ) / 2 };
      state.campusSize = { width: Math.max(maxX - minX, 400), depth: Math.max(maxZ - minZ, 400) };
      buildCampusGround(pts);
      continue;
    }

    if (cat === 'road') {
      const level = ROAD_STYLE[feat.roadLevel] ? feat.roadLevel : 'secondary';
      if (level === 'primary' || level === 'secondary' || level === 'outer') {
        pendingMotorRoads.push({ pts, level });
      } else {
        pendingPedestrianRoads.push({ pts, level });
      }
      const clearRadius = ROAD_STYLE[level].width * 0.5 + 3.4;
      for (let i = 0; i < pts.length - 1; i++) {
        roadObstacles.push({ a: pts[i], b: pts[i + 1], r: clearRadius });
      }
      if (feat.showLabel && feat.shortName) createRoadLabel(feat);
      continue;
    }

    if (cat === 'structure') {
      if (feat.subType !== 'brick_plaza' && feat.subType !== 'stairs_polygon') {
        obstaclePolys.push({ minX: minX - 2.5, maxX: maxX + 2.5, minZ: minZ - 2.5, maxZ: maxZ + 2.5, pts });
      }
      buildStructureCorridor(feat);
      continue;
    }

    if (cat === 'green' && feat.subType !== 'field') {
      if (feat.subType === 'tree_row' && gtype === 'LineString') {
        treeRows.push(pts);
      } else if (gtype === 'Polygon') {
        const key = greenZoneMaterials[feat.subType] ? feat.subType : 'forest';
        if (key === 'flowerbed') {
          buildFlowerBed(pts);
          flowerBeds.push({ pts, minX, maxX, minZ, maxZ });
        } else {
          buildGreenZoneFloor(pts, key, center.z);
          greenZones.push({ subType: key, pts, minX, maxX, minZ, maxZ, isNorthHill: key === 'forest' && center.z < -340 });
        }
        if (feat.showLabel && feat.shortName) createRoadLabel(feat);
      }
      continue;
    }

    state.features.push(feat);
    state.featureMap.set(feat.id, feat);

    if (feat.id === 'main_a' || feat.id === 'main_b' || feat.id === 'main_c' || feat.id === 'main_d') {
      mainAxisFeats[feat.id] = feat;
    }

    if (gtype === 'Polygon') {
      const pad = cat === 'parking' || cat === 'green' ? 3.0 : 5.5;
      obstaclePolys.push({ minX: minX - pad, maxX: maxX + pad, minZ: minZ - pad, maxZ: maxZ + pad, pts });
      if (cat === 'water') {
        buildWaterFeature(feat);
      } else if (cat === 'parking') {
        buildParkingLot(feat);
      } else if (cat === 'green') {
        buildExperimentalField(feat);
      } else if (cat === 'sports' && feat.height < 2) {
        buildSportsField(feat);
      } else if (feat.subType === 'plaza' || feat.id === 'dream_plaza') {
        buildPlazaDeck(feat);
      } else if (feat.subType === 'clock_tower') {
        buildLandmarkClockTower(feat);
      } else if (feat.subType === 'grandstand') {
        buildGrandstand(feat);
      } else if (feat.stiltedGround) {
        buildStiltedDormBuilding(feat);
      } else {
        buildBuildingExtrusion(feat);
      }
    } else if (gtype === 'LineString' && cat === 'gate') {
      buildGatePortal(feat);
    }

    if (feat.showLabel && feat.shortName) {
      createLabelForFeature(feat);
    }
  }

  // 两遍道路合批：先收集全部机动车道，再自动把人行步道/铺砖路/台阶靠近马路的端点平滑吸附到马路路缘，并在穿越主路处自动加斑马线
  const motorSegs = [];
  for (const mr of pendingMotorRoads) {
    collectRoadSegmentForBatch(mr.pts, mr.level);
    const halfW = ROAD_STYLE[mr.level].width * 0.5;
    for (let i = 0; i < mr.pts.length - 1; i++) {
      const a = mr.pts[i], b = mr.pts[i + 1];
      if (Math.hypot(b.x - a.x, b.z - a.z) > 0.4) {
        motorSegs.push({ a, b, halfW, isPrimary: mr.level === 'primary', angle: Math.atan2(b.z - a.z, b.x - a.x) });
      }
    }
  }
  for (const pr of pendingPedestrianRoads) {
    const snappedPts = snapPedestrianPathToMotorRoads(pr.pts, motorSegs);
    collectRoadSegmentForBatch(snappedPts, pr.level);
  }

  // 为主A/B/C/D 靠近中轴线一侧添加实景标志性砖红端头塔楼（还原主教学楼附件实景照片！）
  buildMainAxisRedBrickTowers(mainAxisFeats);

  flushBatchedRoads();
  flushBatchedSimCityProps();
  buildZoneBasedVegetation(greenZones, flowerBeds, treeRows, obstaclePolys, roadObstacles);
  buildCampusTraffic();

  updateCameraBoundsForViewport();
  applyLightingMode(state.lightingMode);
  resetCameraOverview(false);
  renderer.shadowMap.needsUpdate = true;
  state.labelsOrderDirty = true;
  state.labelsFrameDirty = true;
  state.ready = true;
  if (window.AndroidBridge?.onSceneReady) {
    window.AndroidBridge.onSceneReady();
  }
}

function buildCampusGround(pts) {
  const shape = makeShapeWithHoles(pts);
  const geom = new THREE.ExtrudeGeometry(shape, { depth: 0.80, bevelEnabled: false });
  campusGroundMat = new THREE.MeshStandardMaterial({
    color: 0xDDE5D2,
    roughness: 0.94,
    metalness: 0.0,
  });
  const mesh = new THREE.Mesh(geom, campusGroundMat);
  mesh.rotation.x = -Math.PI / 2;
  mesh.position.y = -0.80;
  mesh.receiveShadow = true;
  campusGroup.add(mesh);

  const linePts = [...pts, pts[0]].map((p) => new THREE.Vector3(p.x, 0.25, p.z));
  campusBorderMat = new THREE.LineBasicMaterial({ color: 0xA9B8A3, transparent: true, opacity: 0.9 });
  campusGroup.add(new THREE.Line(new THREE.BufferGeometry().setFromPoints(linePts), campusBorderMat));
}

function buildGreenZoneFloor(pts, styleKey, centerZ) {
  const mat = greenZoneMaterials[styleKey] || greenZoneMaterials.forest;
  const cfg = mat.userData;
  const shape = makeShapeWithHoles(pts);
  const geom = new THREE.ShapeGeometry(shape);
  geom.rotateX(-Math.PI / 2);

  if (styleKey === 'forest' && centerZ < -340) {
    const pos = geom.attributes.position;
    for (let i = 0; i < pos.count; i++) {
      pos.setY(i, northHillHeight(pos.getX(i), pos.getZ(i)));
    }
    geom.computeVertexNormals();
  }

  const mesh = new THREE.Mesh(geom, mat);
  mesh.position.y = cfg.y;
  mesh.renderOrder = cfg.order;
  mesh.receiveShadow = true;
  campusGroup.add(mesh);
}

function buildFlowerBed(pts) {
  const shape = makeShapeWithHoles(pts);
  if (!flowerCurbMat) {
    flowerCurbMat = new THREE.MeshStandardMaterial({ color: 0xDCD5C7, roughness: 0.88 });
  }
  const curbGeom = new THREE.ExtrudeGeometry(shape, { depth: 0.32, bevelEnabled: false });
  curbGeom.rotateX(-Math.PI / 2);
  const curb = new THREE.Mesh(curbGeom, flowerCurbMat);
  curb.position.y = 0.04;
  curb.receiveShadow = true;
  campusGroup.add(curb);

  const topGeom = new THREE.ShapeGeometry(shape);
  topGeom.rotateX(-Math.PI / 2);
  topGeom.computeBoundingBox();
  const c = new THREE.Vector3();
  topGeom.boundingBox.getCenter(c);
  const top = new THREE.Mesh(topGeom, greenZoneMaterials.flowerbed);
  const shrink = 0.93;
  top.scale.set(shrink, 1, shrink);
  top.position.set(c.x * (1 - shrink), 0.38, c.z * (1 - shrink));
  top.renderOrder = 8;
  top.receiveShadow = true;
  campusGroup.add(top);
}

// ---------------- 批处理道路收集器（全部 InstancedMesh 强制 frustumCulled = false） ----------------
const roadBatches = {};
const stairTreadMarks = [];
function ensureRoadBatch(level) {
  if (!roadBatches[level]) roadBatches[level] = { discs: [], bars: [] };
  return roadBatches[level];
}

function collectRoadSegmentForBatch(pts, level) {
  if (pts.length < 2) return;
  const b = ensureRoadBatch(level);
  for (let i = 0; i < pts.length; i++) b.discs.push(pts[i]);

  let totalLen = 0;
  for (let i = 0; i < pts.length - 1; i++) {
    const p1 = pts[i], p2 = pts[i + 1];
    const len = Math.hypot(p2.x - p1.x, p2.z - p1.z);
    if (len < 0.25) continue;
    totalLen += len;
    const angle = Math.atan2(p2.z - p1.z, p2.x - p1.x);
    b.bars.push({ mx: (p1.x + p2.x) / 2, mz: (p1.z + p2.z) / 2, len, angle });

    if (level === 'primary' && len > 8) {
      const dashCount = Math.floor(len / 8.5);
      for (let d = 0; d < dashCount; d++) {
        const t = (d + 0.5) / dashCount;
        roadDashMarks.push({
          x: p1.x + (p2.x - p1.x) * t,
          z: p1.z + (p2.z - p1.z) * t,
          angle,
        });
      }
      // 主干道关键节点斑马线（参考主教学楼前实景照片！）
      if (len > 45) {
        const perpX = -(p2.z - p1.z) / len;
        const perpZ = (p2.x - p1.x) / len;
        const midX = (p1.x + p2.x) * 0.5;
        const midZ = (p1.z + p2.z) * 0.5;
        for (let k = -3; k <= 3; k++) {
          crosswalkStripes.push({
            x: midX + perpX * (k * 1.15),
            z: midZ + perpZ * (k * 1.15),
            angle,
          });
        }
      }
    }

    if ((level === 'primary' || level === 'secondary') && len > 28) {
      const cfg = ROAD_STYLE[level];
      const offset = cfg.width * 0.5 + 1.5;
      const nx = -(p2.z - p1.z) / len;
      const nz = (p2.x - p1.x) / len;
      const step = level === 'primary' ? 42 : 56;
      for (let dist = 18; dist < len - 14; dist += step) {
        const t = dist / len;
        lampSpots.push({
          x: p1.x + (p2.x - p1.x) * t + nx * offset,
          z: p1.z + (p2.z - p1.z) * t + nz * offset,
        });
      }
    }

    if (level === 'stairs') {
      const stepCount = Math.max(3, Math.floor(len / 1.6));
      for (let s = 1; s < stepCount; s++) {
        const t = s / stepCount;
        stairTreadMarks.push({
          x: p1.x + (p2.x - p1.x) * t,
          z: p1.z + (p2.z - p1.z) * t,
          angle,
        });
      }
    }
  }

  if ((level === 'primary' || level === 'secondary') && totalLen > 70) {
    trafficRoadPaths.push({ pts, len: totalLen, primary: level === 'primary' });
  }
}

// 人行步道与马路自然衔接：
// 1. 端点距机动车道中心 <= 11.5m 时自动平滑延展至路心，配合人行道同色路缘与顶层沥青，无缝融进路缘且绝不浮出半圆头
// 2. 人行道直接横穿主干道时，在交叉口自动生成白色过街斑马线
function projectPointOnSeg(px, pz, a, b) {
  const dx = b.x - a.x, dz = b.z - a.z;
  const lenSq = dx * dx + dz * dz;
  if (lenSq < 1e-5) return { x: a.x, z: a.z, d: Math.hypot(px - a.x, pz - a.z) };
  const t = Math.max(0, Math.min(1, ((px - a.x) * dx + (pz - a.z) * dz) / lenSq));
  const qx = a.x + t * dx, qz = a.z + t * dz;
  return { x: qx, z: qz, d: Math.hypot(px - qx, pz - qz) };
}

function segmentCrossPoint(p1, p2, q1, q2) {
  const rx = p2.x - p1.x, rz = p2.z - p1.z;
  const sx = q2.x - q1.x, sz = q2.z - q1.z;
  const denom = rx * sz - rz * sx;
  if (Math.abs(denom) < 1e-5) return null;
  const qpx = q1.x - p1.x, qpz = q1.z - p1.z;
  const t = (qpx * sz - qpz * sx) / denom;
  const u = (qpx * rz - qpz * rx) / denom;
  if (t > 0.05 && t < 0.95 && u > 0.05 && u < 0.95) {
    return { x: p1.x + t * rx, z: p1.z + t * rz };
  }
  return null;
}

function snapPedestrianPathToMotorRoads(rawPts, motorSegs) {
  if (!rawPts || rawPts.length < 2 || !motorSegs.length) return rawPts;
  const pts = rawPts.map((p) => ({ x: p.x, z: p.z }));

  function findSnap(pt) {
    let best = null;
    for (const seg of motorSegs) {
      const proj = projectPointOnSeg(pt.x, pt.z, seg.a, seg.b);
      if (proj.d <= seg.halfW + 7.2 && (!best || proj.d < best.d)) {
        best = { x: proj.x, z: proj.z, d: proj.d };
      }
    }
    return best;
  }

  // 起点与终点若靠近马路，无缝接驳至马路中线（沥青路面盖在上方，路口自然平顺无断缝）
  const startSnap = findSnap(pts[0]);
  if (startSnap && startSnap.d > 0.45) {
    pts.unshift({ x: startSnap.x, z: startSnap.z });
  }
  const endSnap = findSnap(pts[pts.length - 1]);
  if (endSnap && endSnap.d > 0.45) {
    pts.push({ x: endSnap.x, z: endSnap.z });
  }

  // 若步道直接横穿主干道，自动在交汇处画一组精致白色过街斑马线
  for (let i = 0; i < pts.length - 1; i++) {
    for (const seg of motorSegs) {
      if (!seg.isPrimary) continue;
      const hit = segmentCrossPoint(pts[i], pts[i + 1], seg.a, seg.b);
      if (!hit) continue;
      const perpX = -Math.sin(seg.angle);
      const perpZ = Math.cos(seg.angle);
      for (let k = -3; k <= 3; k++) {
        crosswalkStripes.push({
          x: hit.x + perpX * (k * 1.15),
          z: hit.z + perpZ * (k * 1.15),
          angle: seg.angle,
        });
      }
    }
  }
  return pts;
}

function flushBatchedRoads() {
  const unitCircle = new THREE.CircleGeometry(0.5, 14);
  unitCircle.rotateX(-Math.PI / 2);
  const unitPlane = new THREE.PlaneGeometry(1, 1);
  unitPlane.rotateX(-Math.PI / 2);
  const dummy = new THREE.Object3D();

  for (const [level, data] of Object.entries(roadBatches)) {
    const cfg = ROAD_STYLE[level] || ROAD_STYLE.secondary;
    const mats = state.roadMaterials[level];
    const edgeW = cfg.width + (level === 'primary' ? 2.4 : level === 'secondary' ? 1.6 : 0.9);
    const fillW = cfg.width;

    if (data.discs.length > 0) {
      const edgeDiscs = new THREE.InstancedMesh(unitCircle, mats.edge, data.discs.length);
      const fillDiscs = new THREE.InstancedMesh(unitCircle, mats.fill, data.discs.length);
      edgeDiscs.frustumCulled = false;
      fillDiscs.frustumCulled = false;
      edgeDiscs.renderOrder = cfg.edgeOrder;
      fillDiscs.renderOrder = cfg.fillOrder;
      edgeDiscs.receiveShadow = true;
      fillDiscs.receiveShadow = true;
      data.discs.forEach((p, idx) => {
        dummy.rotation.set(0, 0, 0);
        dummy.position.set(p.x, cfg.y, p.z);
        dummy.scale.set(edgeW, 1, edgeW);
        dummy.updateMatrix();
        edgeDiscs.setMatrixAt(idx, dummy.matrix);

        dummy.position.set(p.x, cfg.y + 0.01, p.z);
        dummy.scale.set(fillW, 1, fillW);
        dummy.updateMatrix();
        fillDiscs.setMatrixAt(idx, dummy.matrix);
      });
      edgeDiscs.instanceMatrix.needsUpdate = true;
      fillDiscs.instanceMatrix.needsUpdate = true;
      campusGroup.add(edgeDiscs, fillDiscs);
    }

    if (data.bars.length > 0) {
      const edgeBars = new THREE.InstancedMesh(unitPlane, mats.edge, data.bars.length);
      const fillBars = new THREE.InstancedMesh(unitPlane, mats.fill, data.bars.length);
      edgeBars.frustumCulled = false;
      fillBars.frustumCulled = false;
      edgeBars.renderOrder = cfg.edgeOrder;
      fillBars.renderOrder = cfg.fillOrder;
      edgeBars.receiveShadow = true;
      fillBars.receiveShadow = true;
      data.bars.forEach((seg, idx) => {
        dummy.rotation.set(0, -seg.angle, 0);
        dummy.position.set(seg.mx, cfg.y, seg.mz);
        dummy.scale.set(seg.len, 1, edgeW);
        dummy.updateMatrix();
        edgeBars.setMatrixAt(idx, dummy.matrix);

        dummy.position.set(seg.mx, cfg.y + 0.01, seg.mz);
        dummy.scale.set(seg.len, 1, fillW);
        dummy.updateMatrix();
        fillBars.setMatrixAt(idx, dummy.matrix);
      });
      edgeBars.instanceMatrix.needsUpdate = true;
      fillBars.instanceMatrix.needsUpdate = true;
      campusGroup.add(edgeBars, fillBars);
    }
  }

  if (roadDashMarks.length > 0) {
    roadDashMat = new THREE.MeshBasicMaterial({
      color: 0xF8FAFC,
      transparent: true,
      opacity: 0.72,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -3,
      polygonOffsetUnits: -3,
    });
    const dashes = new THREE.InstancedMesh(unitPlane, roadDashMat, roadDashMarks.length);
    dashes.frustumCulled = false;
    dashes.renderOrder = 17;
    roadDashMarks.forEach((m, idx) => {
      dummy.rotation.set(0, -m.angle, 0);
      dummy.position.set(m.x, 0.152, m.z);
      dummy.scale.set(3.4, 1, 0.34);
      dummy.updateMatrix();
      dashes.setMatrixAt(idx, dummy.matrix);
    });
    dashes.instanceMatrix.needsUpdate = true;
    campusGroup.add(dashes);
  }

  if (crosswalkStripes.length > 0) {
    crosswalkMat = new THREE.MeshBasicMaterial({
      color: 0xFFFFFF,
      transparent: true,
      opacity: 0.78,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -3,
      polygonOffsetUnits: -3,
    });
    const cw = new THREE.InstancedMesh(unitPlane, crosswalkMat, crosswalkStripes.length);
    cw.frustumCulled = false;
    cw.renderOrder = 17;
    crosswalkStripes.forEach((m, idx) => {
      dummy.rotation.set(0, -m.angle, 0);
      dummy.position.set(m.x, 0.155, m.z);
      dummy.scale.set(3.8, 1, 0.56);
      dummy.updateMatrix();
      cw.setMatrixAt(idx, dummy.matrix);
    });
    cw.instanceMatrix.needsUpdate = true;
    campusGroup.add(cw);
  }

  if (stairTreadMarks.length > 0) {
    stairStepBarMat = new THREE.MeshBasicMaterial({
      color: 0x6F6A62,
      transparent: true,
      opacity: 0.65,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -3,
      polygonOffsetUnits: -3,
    });
    const treads = new THREE.InstancedMesh(unitPlane, stairStepBarMat, stairTreadMarks.length);
    treads.frustumCulled = false;
    treads.renderOrder = 14;
    stairTreadMarks.forEach((m, idx) => {
      dummy.rotation.set(0, -m.angle, 0);
      dummy.position.set(m.x, 0.125, m.z);
      dummy.scale.set(0.45, 1, 3.2);
      dummy.updateMatrix();
      treads.setMatrixAt(idx, dummy.matrix);
    });
    treads.instanceMatrix.needsUpdate = true;
    campusGroup.add(treads);
  }
}

// ---------------- 实景还原地标与建筑构建器 ----------------
function buildWaterFeature(feat) {
  const shape = makeShapeWithHoles(feat.pts, feat.holes);
  const geom = new THREE.ShapeGeometry(shape, 16);
  normalizeTopUVs(geom, feat.minX, feat.maxX, feat.minZ, feat.maxZ);
  const mat = new THREE.MeshStandardMaterial({
    color: 0x35A9DE,
    roughness: 0.12,
    metalness: 0.22,
    bumpMap: waterBumpTex,
    bumpScale: 0.28,
    transparent: true,
    opacity: 0.94,
    depthWrite: false,
    polygonOffset: true,
    polygonOffsetFactor: -4,
    polygonOffsetUnits: -4,
  });
  const mesh = new THREE.Mesh(geom, mat);
  mesh.rotation.x = -Math.PI / 2;
  mesh.position.y = 0.28;
  mesh.renderOrder = 19;
  mesh.receiveShadow = true;
  mesh.userData = { featureId: feat.id, role: 'water' };
  campusGroup.add(mesh);

  feat.meshes.push(mesh);
  state.buildingMeshes.push(mesh);
  waterMeshes.push(mesh);
}

function buildParkingLot(feat) {
  const shape = makeShapeWithHoles(feat.pts);
  const geom = new THREE.ShapeGeometry(shape);
  normalizeTopUVs(geom, feat.minX, feat.maxX, feat.minZ, feat.maxZ);
  const mat = new THREE.MeshStandardMaterial({
    map: parkingDayTex,
    roughness: 0.9,
    metalness: 0.0,
    transparent: true,
    opacity: 1.0,
    depthWrite: false,
    polygonOffset: true,
    polygonOffsetFactor: -2,
    polygonOffsetUnits: -2,
  });
  const mesh = new THREE.Mesh(geom, mat);
  mesh.rotation.x = -Math.PI / 2;
  mesh.position.y = 0.15;
  mesh.renderOrder = 6;
  mesh.receiveShadow = true;
  mesh.userData = { featureId: feat.id, role: 'parking' };
  campusGroup.add(mesh);

  feat.meshes.push(mesh);
  state.buildingMeshes.push(mesh);
}

function buildExperimentalField(feat) {
  const shape = makeShapeWithHoles(feat.pts);
  const geom = new THREE.ShapeGeometry(shape);
  normalizeTopUVs(geom, feat.minX, feat.maxX, feat.minZ, feat.maxZ);
  const mat = new THREE.MeshStandardMaterial({
    map: fieldDayTex,
    roughness: 0.92,
    metalness: 0.0,
    transparent: true,
    opacity: 1.0,
    depthWrite: false,
    polygonOffset: true,
    polygonOffsetFactor: -1,
    polygonOffsetUnits: -1,
  });
  const mesh = new THREE.Mesh(geom, mat);
  mesh.rotation.x = -Math.PI / 2;
  mesh.position.y = 0.10;
  mesh.renderOrder = 5;
  mesh.receiveShadow = true;
  mesh.userData = { featureId: feat.id, role: 'field' };
  campusGroup.add(mesh);

  feat.meshes.push(mesh);
  state.buildingMeshes.push(mesh);
}

function resolveSportsTexture(role, dark) {
  switch (role) {
    case 'stadium': return dark ? stadiumNightTex : stadiumDayTex;
    case 'tennis_ten': return dark ? tennisNightTex : tennisDayTex;
    case 'north_sports_complex': return dark ? northComplexNightTex : northComplexDayTex;
    default: return dark ? litBasketNightTex : litBasketDayTex;
  }
}

function buildSportsField(feat) {
  const shape = makeShapeWithHoles(feat.pts);
  const geom = new THREE.ShapeGeometry(shape);
  normalizeTopUVs(geom, feat.minX, feat.maxX, feat.minZ, feat.maxZ);

  const role = feat.id.includes('stadium')
    ? 'stadium'
    : feat.subType === 'tennis_ten' || feat.id.includes('tennis')
      ? 'tennis_ten'
      : feat.subType === 'north_sports_complex'
        ? 'north_sports_complex'
        : 'lit_basketball_grid';

  if (role === 'lit_basketball_grid') {
    floodLightSpots.push(
      { x: feat.minX + 2.5, z: feat.minZ + 2.5 },
      { x: feat.maxX - 2.5, z: feat.minZ + 2.5 },
      { x: feat.minX + 2.5, z: feat.maxZ - 2.5 },
      { x: feat.maxX - 2.5, z: feat.maxZ - 2.5 }
    );
  }

  const mat = new THREE.MeshStandardMaterial({
    map: resolveSportsTexture(role, state.dark),
    roughness: 0.84,
    metalness: 0.0,
    transparent: true,
    opacity: 1.0,
    depthWrite: false,
    polygonOffset: true,
    polygonOffsetFactor: -2,
    polygonOffsetUnits: -2,
  });
  const mesh = new THREE.Mesh(geom, mat);
  mesh.rotation.x = -Math.PI / 2;
  mesh.position.y = 0.18;
  mesh.renderOrder = 7;
  mesh.receiveShadow = true;
  mesh.userData = { featureId: feat.id, role };
  campusGroup.add(mesh);

  feat.meshes.push(mesh);
  state.buildingMeshes.push(mesh);
}

// 梦想广场：采用实景大块浅灰石板方砖铺装，且高度位于步道(0.16)之下，确保铺砖路清晰可见
function buildPlazaDeck(feat) {
  const shape = makeShapeWithHoles(feat.pts, feat.holes);
  const geom = new THREE.ShapeGeometry(shape);
  normalizeTopUVs(geom, feat.minX, feat.maxX, feat.minZ, feat.maxZ);
  const mat = new THREE.MeshStandardMaterial({
    map: dreamPlazaDayTex,
    roughness: 0.88,
    metalness: 0.0,
    transparent: true,
    opacity: 1.0,
    depthWrite: false,
    polygonOffset: true,
    polygonOffsetFactor: -1,
    polygonOffsetUnits: -1,
  });
  const mesh = new THREE.Mesh(geom, mat);
  mesh.rotation.x = -Math.PI / 2;
  mesh.position.y = 0.095;
  mesh.renderOrder = 6;
  mesh.receiveShadow = true;
  mesh.userData = { featureId: feat.id, role: 'plaza' };
  campusGroup.add(mesh);

  feat.meshes.push(mesh);
  state.buildingMeshes.push(mesh);
}

// 实景 1:1 高耸比例还原：图书馆钟楼（总高 72m+ 银色塔尖 = 81.5m，高出 29m 图书馆两倍以上，校园天际线核心地标！）
function buildLandmarkClockTower(feat) {
  const cx = feat.center.x, cz = feat.center.z;
  const totalH = Math.max(feat.height, 72);
  const baseW = 8.4;
  const shaftW = 6.2;

  const group = new THREE.Group();
  group.position.set(cx, 0.14, cz);
  group.rotation.y = -feat.angle;

  // 让竖向三格栅塔身纹理在 39m 修长塔身上纵向重复 2 遍，保持实景细密韵律
  facadeClockShaftPack.map.wrapT = THREE.RepeatWrapping;
  facadeClockShaftPack.map.repeat.set(1, 2);
  facadeClockShaftPack.roughnessMap.wrapT = THREE.RepeatWrapping;
  facadeClockShaftPack.roughnessMap.repeat.set(1, 2);
  facadeClockShaftPack.emissiveMap.wrapT = THREE.RepeatWrapping;
  facadeClockShaftPack.emissiveMap.repeat.set(1, 2);

  const brickMat = new THREE.MeshStandardMaterial({ color: 0x8F362B, roughness: 0.78, metalness: 0.04 });
  const shaftMat = new THREE.MeshStandardMaterial({
    color: 0xFFFFFF,
    map: facadeClockShaftPack.map,
    roughnessMap: facadeClockShaftPack.roughnessMap,
    emissive: new THREE.Color(0xFFDA8A),
    emissiveMap: facadeClockShaftPack.emissiveMap,
    emissiveIntensity: 0.0,
    roughness: 0.88,
    metalness: 0.06,
  });

  if (!clockFaceMat) {
    clockFaceMat = new THREE.MeshStandardMaterial({
      map: clockFaceTex,
      emissive: new THREE.Color(0xFFE8B0),
      emissiveMap: clockFaceTex,
      emissiveIntensity: 0.0,
      roughness: 0.30,
      metalness: 0.05,
    });
  }

  // 1. 深红砖高台基 (0..11.5m)
  const plinthH = 11.5;
  const plinth = new THREE.Mesh(new THREE.BoxGeometry(baseW, plinthH, baseW), brickMat);
  plinth.position.y = plinthH * 0.5;
  plinth.castShadow = true;
  plinth.receiveShadow = true;
  plinth.userData = { featureId: feat.id, role: 'clock_brick' };

  const baseCap = new THREE.Mesh(new THREE.BoxGeometry(baseW + 0.8, 0.9, baseW + 0.8), brickMat);
  baseCap.position.y = plinthH + 0.35;
  baseCap.castShadow = true;
  baseCap.userData = { featureId: feat.id, role: 'clock_brick' };

  // 2. 高耸修长三竖窗红砖主塔身 (11.5..50.5m，足足 39m 挺拔塔身！)
  const shaftH = 39.0;
  const shaft = new THREE.Mesh(new THREE.BoxGeometry(shaftW, shaftH, shaftW), [
    shaftMat, shaftMat, brickMat, brickMat, shaftMat, shaftMat,
  ]);
  shaft.position.y = plinthH + shaftH * 0.5;
  shaft.castShadow = true;
  shaft.receiveShadow = true;
  shaft.userData = { featureId: feat.id, role: 'clock_shaft' };

  // 3. 挑出红砖顶托线脚 (50.5..52.0m)
  const ledge = new THREE.Mesh(new THREE.BoxGeometry(shaftW + 1.3, 1.4, shaftW + 1.3), brickMat);
  ledge.position.y = plinthH + shaftH + 0.7;
  ledge.castShadow = true;
  ledge.userData = { featureId: feat.id, role: 'clock_brick' };

  // 4. 宏伟四面发光大圆钟阁 (52.0..62.0m，全校远处一眼可见)
  const belfryW = shaftW + 0.9;
  const belfryH = 10.0;
  const belfryY0 = plinthH + shaftH + 1.4;
  const belfry = new THREE.Mesh(new THREE.BoxGeometry(belfryW, belfryH, belfryW), [
    clockFaceMat, clockFaceMat, brickMat, brickMat, clockFaceMat, clockFaceMat,
  ]);
  belfry.position.y = belfryY0 + belfryH * 0.5;
  belfry.castShadow = true;
  belfry.userData = { featureId: feat.id, role: 'clock_belfry' };

  // 5. 实景四坡尖顶 + 高耸银色避雷塔尖 (62.0..81.5m)
  const spireBaseY = belfryY0 + belfryH;
  const spireH = Math.max(11.5, totalH - spireBaseY);
  const spire = new THREE.Mesh(new THREE.ConeGeometry(belfryW * 0.74, spireH, 4), brickMat);
  spire.rotation.y = Math.PI / 4;
  spire.position.y = spireBaseY + spireH * 0.5;
  spire.castShadow = true;
  spire.userData = { featureId: feat.id, role: 'clock_brick' };

  const needle = new THREE.Mesh(
    new THREE.CylinderGeometry(0.10, 0.28, 8.0, 6),
    new THREE.MeshStandardMaterial({ color: 0xE2E8F0, metalness: 0.75, roughness: 0.25 })
  );
  needle.position.y = spireBaseY + spireH + 3.8;
  needle.userData = { featureId: feat.id, role: 'clock_needle' };

  group.add(plinth, baseCap, shaft, ledge, belfry, spire, needle);
  campusGroup.add(group);

  const parts = [plinth, baseCap, shaft, ledge, belfry, spire, needle];
  feat.meshes.push(...parts);
  state.buildingMeshes.push(...parts);
}

// 天鹅湖畔 3 级石材阶梯看台
function buildGrandstand(feat) {
  const shape = makeShapeWithHoles(feat.pts, feat.holes);
  const tiers = [
    { scale: 1.0,  h: 1.15, y: 0.14, color: 0xDDD8CE },
    { scale: 0.84, h: 1.15, y: 1.29, color: 0xD2CCC0 },
    { scale: 0.68, h: 1.25, y: 2.44, color: 0xA84A3E },
  ];
  for (const t of tiers) {
    const geom = new THREE.ExtrudeGeometry(shape, { depth: t.h, bevelEnabled: false });
    geom.rotateX(-Math.PI / 2);
    geom.computeBoundingBox();
    const c = new THREE.Vector3();
    geom.boundingBox.getCenter(c);
    const mat = new THREE.MeshStandardMaterial({ color: t.color, roughness: 0.84, metalness: 0.02 });
    const mesh = new THREE.Mesh(geom, mat);
    mesh.scale.set(t.scale, 1, t.scale);
    mesh.position.set(c.x * (1 - t.scale), t.y, c.z * (1 - t.scale));
    mesh.castShadow = true;
    mesh.receiveShadow = true;
    mesh.userData = { featureId: feat.id, role: 'grandstand', baseHex: t.color };
    campusGroup.add(mesh);
    feat.meshes.push(mesh);
    state.buildingMeshes.push(mesh);
  }
}

// 主教学楼 A/B/C/D 实景标志：面向中轴广场的四座砖红端头塔楼（与米白竖窗主翼形成经典红白对比！）
function buildMainAxisRedBrickTowers(mainAxisFeats) {
  const pairs = [
    ['main_a', 'main_b'],
    ['main_c', 'main_d'],
  ];
  for (const [id1, id2] of pairs) {
    const f1 = mainAxisFeats[id1];
    const f2 = mainAxisFeats[id2];
    if (!f1 || !f2) continue;
    const axisX = (f1.center.x + f2.center.x) * 0.5;
    for (const f of [f1, f2]) {
      const innerX = f.center.x < axisX ? f.maxX - 4.2 : f.minX + 4.2;
      const towerH = f.height + 2.4;
      const towerD = Math.min(18.5, (f.maxZ - f.minZ) * 0.78);
      const towerW = 8.6;
      const mat = new THREE.MeshStandardMaterial({
        color: 0x92392D,
        roughness: 0.76,
        metalness: 0.04,
      });
      const mesh = new THREE.Mesh(new THREE.BoxGeometry(towerW, towerH, towerD), mat);
      mesh.position.set(innerX, 0.12 + towerH * 0.5, f.center.z);
      mesh.castShadow = true;
      mesh.receiveShadow = true;
      mesh.userData = { featureId: f.id, role: 'axis_red_tower' };
      campusGroup.add(mesh);
      f.meshes.push(mesh);
      state.buildingMeshes.push(mesh);
    }
  }
}

// 宿舍楼（1楼架空柱廊 + 6层阳台立面 + 屋顶机房与太阳能板）
function buildStiltedDormBuilding(feat) {
  const pilotiH = 3.8;
  const upperH = Math.max(feat.height - pilotiH, 2.8);
  const isEntrance = feat.subType === 'dorm_entrance';
  const shape = makeShapeWithHoles(feat.pts, feat.holes);

  const baseGeom = new THREE.ExtrudeGeometry(shape, { depth: pilotiH, bevelEnabled: false });
  normalizeSideWallUVs(baseGeom, pilotiH, 14);
  const pilotiMat = new THREE.MeshStandardMaterial({
    color: 0xFFFFFF,
    map: pilotiPack.map,
    emissive: new THREE.Color(0xFFD27D),
    emissiveMap: pilotiPack.emissiveMap,
    emissiveIntensity: 0.0,
    roughness: 0.88,
  });
  const baseMesh = new THREE.Mesh(baseGeom, [pilotiMat, pilotiMat]);
  baseMesh.rotation.x = -Math.PI / 2;
  baseMesh.position.y = 0.12;
  baseMesh.castShadow = true;
  baseMesh.receiveShadow = true;
  baseMesh.userData = { featureId: feat.id, role: 'piloti' };

  const upperGeom = new THREE.ExtrudeGeometry(shape, {
    depth: upperH,
    bevelEnabled: true,
    bevelThickness: isEntrance ? 0.22 : 0.34,
    bevelSize: isEntrance ? 0.22 : 0.30,
    bevelSegments: 1,
  });
  normalizeSideWallUVs(upperGeom, upperH, isEntrance ? 12 : 18);

  const pack = isEntrance ? facadeEntrancePack : facadeDormPack;
  const roofMat = new THREE.MeshStandardMaterial({
    color: isEntrance ? 0xB65A4B : 0xD7DCE2,
    roughness: 0.78,
    metalness: 0.04,
  });
  const wallMat = new THREE.MeshStandardMaterial({
    color: 0xF6F0E6,
    map: pack.map,
    roughnessMap: pack.roughnessMap,
    emissive: new THREE.Color(0xFFCB6B),
    emissiveMap: pack.emissiveMap,
    emissiveIntensity: 0.0,
    roughness: 0.90,
    metalness: 0.08,
  });
  const upperMesh = new THREE.Mesh(upperGeom, [roofMat, wallMat]);
  upperMesh.rotation.x = -Math.PI / 2;
  upperMesh.position.y = 0.12 + pilotiH;
  upperMesh.castShadow = true;
  upperMesh.receiveShadow = true;
  upperMesh.userData = { featureId: feat.id, role: isEntrance ? 'dorm_entrance' : 'building' };

  campusGroup.add(baseMesh, upperMesh);
  feat.meshes.push(baseMesh, upperMesh);
  state.buildingMeshes.push(baseMesh, upperMesh);

  if (!isEntrance) {
    const spanX = feat.maxX - feat.minX;
    const spanZ = feat.maxZ - feat.minZ;
    const longSpan = Math.max(spanX, spanZ);
    const roofY = 0.12 + pilotiH + upperH + 0.34;
    const cosA = Math.cos(feat.angle), sinA = Math.sin(feat.angle);

    for (const off of [-longSpan * 0.27, longSpan * 0.27]) {
      penthouseProps.push({
        x: feat.center.x + cosA * off,
        y: roofY,
        z: feat.center.z + sinA * off,
        w: 5.8, d: 4.5, h: 2.6,
        angle: feat.angle,
      });
    }
    for (const off of [-longSpan * 0.13, 0, longSpan * 0.13]) {
      solarProps.push({ x: feat.center.x + cosA * off, y: roofY + 0.42, z: feat.center.z + sinA * off - 1.6, angle: feat.angle });
      solarProps.push({ x: feat.center.x + cosA * off, y: roofY + 0.42, z: feat.center.z + sinA * off + 2.0, angle: feat.angle });
    }
  }
}

// 普通 3D 建筑（按实景区分：主楼群米白竖窗 / 理文学院楼群深红砖+米白压顶 / 图书馆红砖圆窗+玻璃幕墙 / 食堂雨篷 / 体育馆银白弧顶）
function buildBuildingExtrusion(feat) {
  const shape = makeShapeWithHoles(feat.pts, feat.holes);
  const h = Math.max(feat.height, 1.0);
  const isEntrance = feat.subType === 'dorm_entrance';
  const isGym = feat.id === 'gymnasium' || feat.name.includes('体育馆');
  const isLibrary = feat.id === 'library';
  const isMainTeaching = feat.id.startsWith('main_');
  const isRedBrickAcademic = feat.id.startsWith('sci_') || feat.id.startsWith('art_');

  const geom = new THREE.ExtrudeGeometry(shape, {
    depth: h,
    bevelEnabled: h >= 4,
    bevelThickness: isEntrance ? 0.22 : 0.34,
    bevelSize: isEntrance ? 0.24 : 0.30,
    bevelSegments: 1,
  });
  const tileW = isLibrary ? 26 : isMainTeaching ? 18 : feat.category === 'dining' ? 14 : 18;
  normalizeSideWallUVs(geom, h, tileW);

  let pack = facadeServicePack;
  let roofHex = 0xD6D2C7;
  let wallTint = 0xFFFFFF;
  let role = 'building';

  if (isEntrance) {
    pack = facadeEntrancePack;
    roofHex = 0xB65A4B;
    wallTint = 0xF6F0E6;
    role = 'dorm_entrance';
  } else if (isLibrary) {
    pack = facadeLibraryPack;
    roofHex = 0x8F382D;
    wallTint = 0xFFFFFF;
    role = 'library';
  } else if (isMainTeaching) {
    pack = facadeMainTeachingPack;
    roofHex = 0xD9D4C8;
    wallTint = 0xFFFFFF;
    role = 'main_teaching';
  } else if (isRedBrickAcademic) {
    pack = facadeRedBrickPack;
    roofHex = 0xDFD9CA; // 实景顶部米白女儿墙压顶包围的浅色屋面
    wallTint = 0xFFFFFF;
    role = 'red_brick_academic';
  } else if (feat.category === 'dining') {
    pack = facadeDiningPack;
    roofHex = 0xC86442;
    wallTint = 0xF8ECE0;
  } else if (isGym) {
    pack = facadeServicePack;
    roofHex = 0xE5EDF5;
    wallTint = 0xF2F5F8;
    role = 'gym';
  } else if (feat.category === 'teaching') {
    pack = facadeRedBrickPack;
    roofHex = 0xDFD9CA;
    wallTint = 0xFFFFFF;
    role = 'red_brick_academic';
  } else {
    pack = facadeServicePack;
    roofHex = 0x9C4642;
    wallTint = 0xF3EFE8;
  }

  const roofMat = new THREE.MeshStandardMaterial({
    color: roofHex,
    roughness: isGym ? 0.38 : 0.76,
    metalness: isGym ? 0.22 : 0.05,
  });
  const wallMat = new THREE.MeshStandardMaterial({
    color: wallTint,
    map: pack.map,
    roughnessMap: pack.roughnessMap,
    emissive: new THREE.Color(0xFFCE70),
    emissiveMap: pack.emissiveMap,
    emissiveIntensity: 0.0,
    roughness: 0.90,
    metalness: 0.08,
  });

  const mesh = new THREE.Mesh(geom, [roofMat, wallMat]);
  mesh.rotation.x = -Math.PI / 2;
  mesh.position.y = 0.12 + feat.baseHeight;
  mesh.castShadow = true;
  mesh.receiveShadow = true;
  mesh.userData = { featureId: feat.id, role, baseRoofHex: roofHex, baseWallHex: wallTint };
  campusGroup.add(mesh);

  feat.meshes.push(mesh);
  state.buildingMeshes.push(mesh);

  // 图书馆屋顶白色几何采光天窗棱锥（实景照片图书馆顶特征！）
  if (isLibrary) {
    const prism = new THREE.Mesh(
      new THREE.ConeGeometry(11, 6.5, 4),
      new THREE.MeshStandardMaterial({ color: 0xD8ECFA, roughness: 0.18, metalness: 0.25 })
    );
    prism.rotation.y = Math.PI / 4;
    prism.position.set(feat.center.x, 0.12 + h + 3.2, feat.center.z);
    prism.castShadow = true;
    prism.userData = { featureId: feat.id, role: 'gym_arch' };
    campusGroup.add(prism);
    feat.meshes.push(prism);
    state.buildingMeshes.push(prism);
    return;
  }

  // 体育馆大跨度银白弧形屋盖
  if (isGym) {
    const spanX = (feat.maxX - feat.minX) * 0.86;
    const spanZ = (feat.maxZ - feat.minZ) * 0.74;
    const archGeom = new THREE.CylinderGeometry(spanZ * 0.5, spanZ * 0.5, spanX, 16, 1, false, 0, Math.PI);
    archGeom.rotateZ(Math.PI / 2);
    archGeom.scale(1, 0.26, 1);
    const archMat = new THREE.MeshStandardMaterial({ color: 0xEAF1F8, roughness: 0.35, metalness: 0.25 });
    const arch = new THREE.Mesh(archGeom, archMat);
    arch.position.set(feat.center.x, 0.12 + h + 0.1, feat.center.z);
    arch.rotation.y = -feat.angle;
    arch.castShadow = true;
    arch.userData = { featureId: feat.id, role: 'gym_arch' };
    campusGroup.add(arch);
    feat.meshes.push(arch);
    state.buildingMeshes.push(arch);
    return;
  }

  // 屋顶机电间与空调机组
  const spanX = feat.maxX - feat.minX;
  const spanZ = feat.maxZ - feat.minZ;
  if (!isEntrance && feat.holes.length === 0 && h >= 8 && spanX > 18 && spanZ > 14) {
    const roofY = 0.12 + feat.baseHeight + h + 0.34;
    penthouseProps.push({
      x: feat.center.x,
      y: roofY,
      z: feat.center.z,
      w: Math.min(10.5, spanX * 0.24),
      d: Math.min(7.2, spanZ * 0.24),
      h: 2.4,
      angle: feat.angle,
    });
    const cosA = Math.cos(feat.angle), sinA = Math.sin(feat.angle);
    for (const k of [-3.4, 0, 3.4]) {
      acProps.push({
        x: feat.center.x + cosA * k - sinA * 4.6,
        y: roofY + 0.52,
        z: feat.center.z + sinA * k + cosA * 4.6,
        angle: feat.angle,
      });
    }
  }
}

// 空中连廊（实景黑钢架玻璃双层连廊+支撑圆柱） / 风雨连廊（实景米白开放石柱廊，绝不遮挡下方步道！） / 铺砖平地 / 大台阶
function buildStructureCorridor(feat) {
  const shape = makeShapeWithHoles(feat.pts);
  if (feat.subType === 'brick_plaza') {
    const geom = new THREE.ShapeGeometry(shape);
    normalizeTopUVs(geom, feat.minX, feat.maxX, feat.minZ, feat.maxZ);
    const mat = new THREE.MeshStandardMaterial({
      map: stonePlazaDayTex,
      roughness: 0.88,
      metalness: 0.0,
      transparent: true,
      opacity: 1.0,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -2,
      polygonOffsetUnits: -2,
    });
    const mesh = new THREE.Mesh(geom, mat);
    mesh.rotation.x = -Math.PI / 2;
    mesh.position.y = 0.11;
    mesh.renderOrder = 6;
    mesh.receiveShadow = true;
    mesh.userData = { role: 'brick_plaza' };
    campusGroup.add(mesh);
    state.structureMeshes.push(mesh);
    return;
  }

  if (feat.subType === 'stairs_polygon') {
    const geom = new THREE.ShapeGeometry(shape);
    normalizeTopUVs(geom, feat.minX, feat.maxX, feat.minZ, feat.maxZ);
    const mat = new THREE.MeshStandardMaterial({
      map: stairsDayTex,
      roughness: 0.88,
      metalness: 0.0,
      transparent: true,
      opacity: 1.0,
      depthWrite: false,
      polygonOffset: true,
      polygonOffsetFactor: -3,
      polygonOffsetUnits: -3,
    });
    const mesh = new THREE.Mesh(geom, mat);
    mesh.rotation.x = -Math.PI / 2;
    mesh.position.y = 0.26;
    mesh.renderOrder = 19;
    mesh.receiveShadow = true;
    mesh.userData = { role: 'stairs_polygon' };
    campusGroup.add(mesh);
    state.structureMeshes.push(mesh);
    return;
  }

  if (feat.subType === 'skywalk') {
    const bodyH = Math.max(feat.height - feat.baseHeight, 5.2);
    const geom = new THREE.ExtrudeGeometry(shape, {
      depth: bodyH,
      bevelEnabled: false,
    });
    normalizeSideWallUVs(geom, bodyH, 10);
    const roofMat = new THREE.MeshStandardMaterial({ color: 0x323D4B, roughness: 0.55, metalness: 0.25 });
    const glassWallMat = new THREE.MeshStandardMaterial({
      color: 0xDCEEFF,
      map: skywalkGlassTex,
      roughness: 0.16,
      metalness: 0.35,
      transparent: true,
      opacity: 0.86,
    });
    const mesh = new THREE.Mesh(geom, [roofMat, glassWallMat]);
    mesh.rotation.x = -Math.PI / 2;
    mesh.position.y = feat.baseHeight;
    mesh.castShadow = true;
    mesh.receiveShadow = true;
    mesh.userData = { role: 'skywalk' };
    campusGroup.add(mesh);
    state.structureMeshes.push(mesh);

    // 主A-主B 跨广场中轴空中连廊（宽跨度）底部对称立两根高大石材圆柱（100% 还原实景照片！）
    const spanX = feat.maxX - feat.minX;
    if (spanX > 20 && feat.baseHeight > 3) {
      const colH = feat.baseHeight + 0.2;
      const colMat = new THREE.MeshStandardMaterial({ color: 0xD8D3C7, roughness: 0.78 });
      const colGeom = new THREE.CylinderGeometry(0.85, 0.92, colH, 12);
      for (const sx of [-spanX * 0.24, spanX * 0.24]) {
        const col = new THREE.Mesh(colGeom, colMat);
        col.position.set(feat.center.x + sx, colH * 0.5, feat.center.z);
        col.castShadow = true;
        col.userData = { role: 'covered_col' };
        campusGroup.add(col);
        state.structureMeshes.push(col);
      }
    }
  } else {
    // 风雨连廊（实景：米白色开放高柱廊 + 平直米白顶盖，底层完全通透让步道/台阶清晰穿过！）
    const pillarH = 4.2;
    const roofThick = 0.72;
    const roofGeom = new THREE.ExtrudeGeometry(shape, {
      depth: roofThick,
      bevelEnabled: true,
      bevelThickness: 0.14,
      bevelSize: 0.22,
      bevelSegments: 1,
    });
    const roofMat = new THREE.MeshStandardMaterial({ color: 0xE6E0D2, roughness: 0.72, metalness: 0.04 });
    const roofMesh = new THREE.Mesh(roofGeom, roofMat);
    roofMesh.rotation.x = -Math.PI / 2;
    roofMesh.position.y = 0.14 + pillarH;
    roofMesh.castShadow = true;
    roofMesh.receiveShadow = true;
    roofMesh.userData = { role: 'covered_roof' };
    campusGroup.add(roofMesh);
    state.structureMeshes.push(roofMesh);

    // 沿外轮廓每隔 7.5m 竖立纤细米白方柱，还原理科楼同款通透柱廊
    const colMat = new THREE.MeshStandardMaterial({ color: 0xDFD8C8, roughness: 0.78 });
    const colGeom = new THREE.BoxGeometry(0.65, pillarH, 0.65);
    const placedCols = [];
    for (let i = 0; i < feat.pts.length; i++) {
      const a = feat.pts[i], b = feat.pts[(i + 1) % feat.pts.length];
      const segLen = Math.hypot(b.x - a.x, b.z - a.z);
      const count = Math.max(1, Math.round(segLen / 7.5));
      for (let k = 0; k < count; k++) {
        const t = k / count;
        const px = a.x + (b.x - a.x) * t;
        const pz = a.z + (b.z - a.z) * t;
        if (placedCols.some((c) => Math.hypot(c.x - px, c.z - pz) < 3.0)) continue;
        placedCols.push({ x: px, z: pz });
        const col = new THREE.Mesh(colGeom, colMat);
        col.position.set(px, 0.14 + pillarH * 0.5, pz);
        col.castShadow = true;
        col.userData = { role: 'covered_col' };
        campusGroup.add(col);
        state.structureMeshes.push(col);
      }
    }
  }
}

function buildGatePortal(feat) {
  const a = feat.pts[0];
  const b = feat.pts[feat.pts.length - 1];
  const span = Math.max(Math.hypot(b.x - a.x, b.z - a.z), 13.5);
  const angle = -Math.atan2(b.z - a.z, b.x - a.x);
  const h = Math.max(feat.height, 7.6);

  const group = new THREE.Group();
  group.position.set(feat.center.x, 0.1, feat.center.z);
  group.rotation.y = angle;

  const pillarMat = new THREE.MeshStandardMaterial({ color: 0xF3ECE2, roughness: 0.62, metalness: 0.05 });
  const roofMat = new THREE.MeshStandardMaterial({ color: 0xA64236, roughness: 0.58, metalness: 0.08 });

  const leftPillar = new THREE.Mesh(new THREE.BoxGeometry(2.3, h, 2.5), pillarMat);
  leftPillar.position.set(-span * 0.47, h / 2, 0);
  leftPillar.castShadow = true;
  leftPillar.userData = { featureId: feat.id, role: 'gate_pillar' };

  const rightPillar = new THREE.Mesh(new THREE.BoxGeometry(2.3, h, 2.5), pillarMat);
  rightPillar.position.set(span * 0.47, h / 2, 0);
  rightPillar.castShadow = true;
  rightPillar.userData = { featureId: feat.id, role: 'gate_pillar' };

  const lintel = new THREE.Mesh(new THREE.BoxGeometry(span * 1.12, 1.8, 3.2), pillarMat);
  lintel.position.set(0, h + 0.5, 0);
  lintel.castShadow = true;
  lintel.userData = { featureId: feat.id, role: 'gate_pillar' };

  const cap = new THREE.Mesh(new THREE.BoxGeometry(span * 1.20, 0.9, 3.8), roofMat);
  cap.position.set(0, h + 1.8, 0);
  cap.castShadow = true;
  cap.userData = { featureId: feat.id, role: 'gate_roof' };

  group.add(leftPillar, rightPillar, lintel, cap);
  campusGroup.add(group);

  feat.meshes.push(leftPillar, rightPillar, lintel, cap);
  state.buildingMeshes.push(leftPillar, rightPillar, lintel, cap);
}

// ---------------- 批处理模拟城市屋顶机电、路灯与球场灯 ----------------
function flushBatchedSimCityProps() {
  const dummy = new THREE.Object3D();

  if (penthouseProps.length > 0) {
    const unitBox = new THREE.BoxGeometry(1, 1, 1);
    roofPenthouseBodyMat = new THREE.MeshStandardMaterial({ color: 0xECE6DC, roughness: 0.82 });
    roofPenthouseCapMat = new THREE.MeshStandardMaterial({ color: 0xA6473C, roughness: 0.70 });
    const bodies = new THREE.InstancedMesh(unitBox, roofPenthouseBodyMat, penthouseProps.length);
    const caps = new THREE.InstancedMesh(unitBox, roofPenthouseCapMat, penthouseProps.length);
    bodies.frustumCulled = false;
    caps.frustumCulled = false;
    bodies.castShadow = true;
    bodies.receiveShadow = true;
    penthouseProps.forEach((p, idx) => {
      dummy.position.set(p.x, p.y + p.h * 0.5, p.z);
      dummy.rotation.set(0, -p.angle, 0);
      dummy.scale.set(p.w, p.h, p.d);
      dummy.updateMatrix();
      bodies.setMatrixAt(idx, dummy.matrix);

      dummy.position.set(p.x, p.y + p.h + 0.24, p.z);
      dummy.scale.set(p.w + 0.55, 0.48, p.d + 0.55);
      dummy.updateMatrix();
      caps.setMatrixAt(idx, dummy.matrix);
    });
    bodies.instanceMatrix.needsUpdate = true;
    caps.instanceMatrix.needsUpdate = true;
    campusGroup.add(bodies, caps);
  }

  if (solarProps.length > 0) {
    const panelGeom = new THREE.BoxGeometry(5.2, 0.16, 2.3);
    solarPanelMat = new THREE.MeshStandardMaterial({ color: 0x1F3E66, roughness: 0.16, metalness: 0.65 });
    const mesh = new THREE.InstancedMesh(panelGeom, solarPanelMat, solarProps.length);
    mesh.frustumCulled = false;
    mesh.castShadow = true;
    solarProps.forEach((p, idx) => {
      dummy.position.set(p.x, p.y, p.z);
      dummy.rotation.set(0.28, -p.angle, 0);
      dummy.scale.set(1, 1, 1);
      dummy.updateMatrix();
      mesh.setMatrixAt(idx, dummy.matrix);
    });
    mesh.instanceMatrix.needsUpdate = true;
    campusGroup.add(mesh);
  }

  if (acProps.length > 0) {
    const acGeom = new THREE.BoxGeometry(1.6, 1.0, 1.2);
    acUnitMat = new THREE.MeshStandardMaterial({ color: 0xCBD5E1, roughness: 0.62, metalness: 0.18 });
    const mesh = new THREE.InstancedMesh(acGeom, acUnitMat, acProps.length);
    mesh.frustumCulled = false;
    acProps.forEach((p, idx) => {
      dummy.position.set(p.x, p.y, p.z);
      dummy.rotation.set(0, -p.angle, 0);
      dummy.scale.set(1, 1, 1);
      dummy.updateMatrix();
      mesh.setMatrixAt(idx, dummy.matrix);
    });
    mesh.instanceMatrix.needsUpdate = true;
    campusGroup.add(mesh);
  }

  lampBulbMat = new THREE.MeshStandardMaterial({
    color: 0xFFF8E1,
    emissive: 0xFFCE6B,
    emissiveIntensity: 0.1,
    roughness: 0.2,
  });
  if (lampSpots.length > 0) {
    const poleGeom = new THREE.CylinderGeometry(0.11, 0.17, 5.2, 5);
    const bulbGeom = new THREE.SphereGeometry(0.42, 7, 7);
    const poleMat = new THREE.MeshStandardMaterial({ color: 0x334155, roughness: 0.5, metalness: 0.45 });
    const poles = new THREE.InstancedMesh(poleGeom, poleMat, lampSpots.length);
    const bulbs = new THREE.InstancedMesh(bulbGeom, lampBulbMat, lampSpots.length);
    poles.frustumCulled = false;
    bulbs.frustumCulled = false;
    lampSpots.forEach((l, idx) => {
      dummy.rotation.set(0, 0, 0);
      dummy.scale.set(1, 1, 1);
      dummy.position.set(l.x, 2.6, l.z);
      dummy.updateMatrix();
      poles.setMatrixAt(idx, dummy.matrix);

      dummy.position.set(l.x, 5.35, l.z);
      dummy.updateMatrix();
      bulbs.setMatrixAt(idx, dummy.matrix);
    });
    poles.instanceMatrix.needsUpdate = true;
    bulbs.instanceMatrix.needsUpdate = true;
    campusGroup.add(poles, bulbs);
  }

  floodBulbMat = new THREE.MeshStandardMaterial({
    color: 0xFFFFFF,
    emissive: 0xE0F2FE,
    emissiveIntensity: 0.1,
    roughness: 0.2,
  });
  if (floodLightSpots.length > 0) {
    const poleGeom = new THREE.CylinderGeometry(0.16, 0.24, 11.5, 6);
    const headGeom = new THREE.BoxGeometry(1.8, 0.65, 0.65);
    const poleMat = new THREE.MeshStandardMaterial({ color: 0x475569, roughness: 0.45, metalness: 0.55 });
    const poles = new THREE.InstancedMesh(poleGeom, poleMat, floodLightSpots.length);
    const heads = new THREE.InstancedMesh(headGeom, floodBulbMat, floodLightSpots.length);
    poles.frustumCulled = false;
    heads.frustumCulled = false;
    floodLightSpots.forEach((l, idx) => {
      dummy.rotation.set(0, 0, 0);
      dummy.scale.set(1, 1, 1);
      dummy.position.set(l.x, 5.75, l.z);
      dummy.updateMatrix();
      poles.setMatrixAt(idx, dummy.matrix);

      dummy.position.set(l.x, 11.65, l.z);
      dummy.updateMatrix();
      heads.setMatrixAt(idx, dummy.matrix);
    });
    poles.instanceMatrix.needsUpdate = true;
    heads.instanceMatrix.needsUpdate = true;
    campusGroup.add(poles, heads);
  }
}

// ---------------- 真实分区植被 + 彩色花坛（全部 frustumCulled = false） ----------------
function buildZoneBasedVegetation(greenZones, flowerBeds, treeRows, obstacles, roadObstacles) {
  const rand = makeSeededRand(20261204);

  function isBlockedByBuilding(x, z) {
    for (const obs of obstacles) {
      if (x >= obs.minX && x <= obs.maxX && z >= obs.minZ && z <= obs.maxZ) {
        if (pointInPoly(x, z, obs.pts)) return true;
      }
    }
    return false;
  }

  function isBlockedByRoad(x, z, extraScale = 1.0) {
    for (const seg of roadObstacles) {
      if (distToSegment(x, z, seg.a, seg.b) < seg.r * extraScale) return true;
    }
    return false;
  }

  const trees = [];
  const shrubs = [];
  const flowers = [];

  for (const zone of greenZones) {
    const step = zone.subType === 'forest'
      ? 12.5
      : zone.subType === 'sparse_woods'
        ? 19.0
        : zone.subType === 'lawn'
          ? 21.0
          : 15.0;

    for (let gx = zone.minX + step * 0.4; gx < zone.maxX; gx += step) {
      for (let gz = zone.minZ + step * 0.4; gz < zone.maxZ; gz += step) {
        const x = gx + (rand() - 0.5) * step * 0.70;
        const z = gz + (rand() - 0.5) * step * 0.70;
        if (!pointInPoly(x, z, zone.pts)) continue;
        if (isBlockedByBuilding(x, z) || isBlockedByRoad(x, z, 0.85)) continue;
        const hillY = zone.isNorthHill ? northHillHeight(x, z) : 0;

        if (zone.subType === 'forest') {
          if (rand() < 0.86) trees.push({ x, z, y: hillY, scale: 0.92 + rand() * 0.58, tone: Math.floor(rand() * 4) });
          else shrubs.push({ x, z, y: hillY, scale: 0.65 + rand() * 0.42 });
        } else if (zone.subType === 'sparse_woods') {
          if (rand() < 0.76) trees.push({ x, z, y: hillY, scale: 0.80 + rand() * 0.40, tone: Math.floor(rand() * 4) });
          else shrubs.push({ x, z, y: hillY, scale: 0.55 + rand() * 0.35 });
        } else if (zone.subType === 'lawn') {
          if (rand() < 0.22) shrubs.push({ x, z, y: 0, scale: 0.42 + rand() * 0.30 });
        } else {
          const r = rand();
          if (r < 0.40) shrubs.push({ x, z, y: 0, scale: 0.48 + rand() * 0.38 });
          else if (r < 0.50) trees.push({ x, z, y: 0, scale: 0.70 + rand() * 0.28, tone: Math.floor(rand() * 4) });
        }
      }
    }
  }

  for (const fb of flowerBeds) {
    const step = 6.0;
    for (let gx = fb.minX + 2.0; gx < fb.maxX - 2.0; gx += step) {
      for (let gz = fb.minZ + 2.0; gz < fb.maxZ - 2.0; gz += step) {
        const x = gx + (rand() - 0.5) * 2.8;
        const z = gz + (rand() - 0.5) * 2.8;
        if (!pointInPoly(x, z, fb.pts)) continue;
        if (isBlockedByBuilding(x, z)) continue;
        const r = rand();
        if (r < 0.54) flowers.push({ x, z, scale: 0.55 + rand() * 0.40, tone: Math.floor(rand() * 4) });
        else if (r < 0.74) shrubs.push({ x, z, y: 0.32, scale: 0.42 + rand() * 0.26 });
      }
    }
  }

  const rowSpacing = 11.2;
  for (const line of treeRows) {
    if (line.length < 2) continue;
    let carry = rowSpacing * 0.35;
    for (let i = 0; i < line.length - 1; i++) {
      const a = line[i], b = line[i + 1];
      const segLen = Math.hypot(b.x - a.x, b.z - a.z);
      if (segLen < 0.5) continue;
      let d = carry;
      while (d <= segLen) {
        const t = d / segLen;
        const x = a.x + (b.x - a.x) * t;
        const z = a.z + (b.z - a.z) * t;
        if (!isBlockedByBuilding(x, z)) {
          trees.push({ x, z, y: 0, scale: 0.84 + rand() * 0.18, tone: Math.floor(rand() * 4) });
        }
        d += rowSpacing;
      }
      carry = d - segLen;
    }
  }

  const dummy = new THREE.Object3D();
  const color = new THREE.Color();

  if (trees.length > 0) {
    const trunkGeom = new THREE.CylinderGeometry(0.38, 0.62, 3.2, 6);
    trunkGeom.translate(0, 1.6, 0);
    treeTrunkMat = new THREE.MeshStandardMaterial({ color: 0x6F513B, roughness: 0.94 });
    const trunks = new THREE.InstancedMesh(trunkGeom, treeTrunkMat, trees.length);
    trunks.frustumCulled = false;
    trunks.castShadow = true;

    const canopyGeom = new THREE.DodecahedronGeometry(3.1, 1);
    canopyGeom.translate(0, 5.1, 0);
    treeCanopyMat = new THREE.MeshStandardMaterial({ color: 0xFFFFFF, roughness: 0.82 });
    const canopies = new THREE.InstancedMesh(canopyGeom, treeCanopyMat, trees.length);
    canopies.frustumCulled = false;
    canopies.castShadow = true;
    canopies.receiveShadow = true;

    const palette = [0x4DA452, 0x63B95B, 0x3E8D4D, 0x88BF59];
    trees.forEach((p, idx) => {
      dummy.position.set(p.x, p.y + 0.1, p.z);
      dummy.scale.set(p.scale, p.scale * (0.90 + (idx % 3) * 0.10), p.scale);
      dummy.rotation.set(0, (idx * 1.7) % (Math.PI * 2), 0);
      dummy.updateMatrix();
      trunks.setMatrixAt(idx, dummy.matrix);
      canopies.setMatrixAt(idx, dummy.matrix);
      color.setHex(palette[p.tone]);
      canopies.setColorAt(idx, color);
    });
    trunks.instanceMatrix.needsUpdate = true;
    canopies.instanceMatrix.needsUpdate = true;
    if (canopies.instanceColor) canopies.instanceColor.needsUpdate = true;
    campusGroup.add(trunks, canopies);
  }

  if (shrubs.length > 0) {
    const shrubGeom = new THREE.DodecahedronGeometry(1.9, 0);
    shrubGeom.scale(1.15, 0.72, 1.15);
    shrubGeom.translate(0, 1.0, 0);
    shrubMat = new THREE.MeshStandardMaterial({ color: 0xFFFFFF, roughness: 0.88 });
    const shrubMesh = new THREE.InstancedMesh(shrubGeom, shrubMat, shrubs.length);
    shrubMesh.frustumCulled = false;
    shrubMesh.castShadow = true;
    shrubMesh.receiveShadow = true;

    const shrubPalette = [0x58A658, 0x6EB866, 0x458E4E, 0x7FC064];
    shrubs.forEach((p, idx) => {
      dummy.position.set(p.x, p.y + 0.08, p.z);
      dummy.scale.set(p.scale, p.scale, p.scale);
      dummy.rotation.set(0, (idx * 2.1) % (Math.PI * 2), 0);
      dummy.updateMatrix();
      shrubMesh.setMatrixAt(idx, dummy.matrix);
      color.setHex(shrubPalette[idx % shrubPalette.length]);
      shrubMesh.setColorAt(idx, color);
    });
    shrubMesh.instanceMatrix.needsUpdate = true;
    if (shrubMesh.instanceColor) shrubMesh.instanceColor.needsUpdate = true;
    campusGroup.add(shrubMesh);
  }

  if (flowers.length > 0) {
    const bloomGeom = new THREE.DodecahedronGeometry(1.15, 0);
    bloomGeom.scale(1.2, 0.65, 1.2);
    bloomGeom.translate(0, 0.55, 0);
    flowerBloomMat = new THREE.MeshStandardMaterial({ color: 0xFFFFFF, roughness: 0.78 });
    const bloomMesh = new THREE.InstancedMesh(bloomGeom, flowerBloomMat, flowers.length);
    bloomMesh.frustumCulled = false;
    const bloomPalette = [0xF472B6, 0xFBBF24, 0xFB7185, 0xC084FC];
    flowers.forEach((p, idx) => {
      dummy.position.set(p.x, 0.38, p.z);
      dummy.scale.set(p.scale, p.scale, p.scale);
      dummy.rotation.set(0, (idx * 1.9) % (Math.PI * 2), 0);
      dummy.updateMatrix();
      bloomMesh.setMatrixAt(idx, dummy.matrix);
      color.setHex(bloomPalette[p.tone]);
      bloomMesh.setColorAt(idx, color);
    });
    bloomMesh.instanceMatrix.needsUpdate = true;
    if (bloomMesh.instanceColor) bloomMesh.instanceColor.needsUpdate = true;
    campusGroup.add(bloomMesh);
  }
}

// ---------------- 活校园穿梭小巴与小车 ----------------
function buildCampusTraffic() {
  if (!trafficRoadPaths.length) return;
  const rand = makeSeededRand(999);
  const colors = [0xFFFFFF, 0x38BDF8, 0xF59E0B, 0xFB7185, 0x34D399, 0xE2E8F0];
  const headMat = new THREE.MeshBasicMaterial({ color: 0xFFF2AD });
  const cabinMat = new THREE.MeshStandardMaterial({ color: 0x334155, roughness: 0.16, metalness: 0.35 });
  const stripeMat = new THREE.MeshStandardMaterial({ color: 0x2563EB, roughness: 0.35 });

  const count = Math.min(16, Math.max(8, trafficRoadPaths.length));
  for (let i = 0; i < count; i++) {
    const rp = trafficRoadPaths[i % trafficRoadPaths.length];
    const isShuttle = i % 3 === 0;
    const g = new THREE.Group();
    const len = isShuttle ? 4.6 : 3.2;
    const w = isShuttle ? 2.0 : 1.6;
    const h = isShuttle ? 1.85 : 1.1;

    const body = new THREE.Mesh(
      new THREE.BoxGeometry(len, h, w),
      new THREE.MeshStandardMaterial({ color: isShuttle ? 0xFFFFFF : colors[i % colors.length], roughness: 0.35, metalness: 0.15 })
    );
    body.position.y = h * 0.5 + 0.32;
    g.add(body);

    if (isShuttle) {
      const stripe = new THREE.Mesh(new THREE.BoxGeometry(len + 0.04, 0.38, w + 0.04), stripeMat);
      stripe.position.y = 1.22;
      g.add(stripe);
    } else {
      const cabin = new THREE.Mesh(new THREE.BoxGeometry(len * 0.52, 0.7, w * 0.84), cabinMat);
      cabin.position.set(-0.2, h + 0.56, 0);
      g.add(cabin);
    }
    const head = new THREE.Mesh(new THREE.BoxGeometry(0.14, 0.26, w * 0.72), headMat);
    head.position.set(len * 0.5 + 0.02, 0.82, 0);
    g.add(head);

    carsGroup.add(g);
    campusCars.push({
      mesh: g,
      rp,
      t: rand(),
      dir: rand() > 0.5 ? 1 : -1,
      speed: (isShuttle ? 11 : 15) + rand() * 5,
      laneOffset: rp.primary ? 2.1 : 1.2,
    });
  }
}

function sampleTrafficPoint(pts, totalLen, frac) {
  let target = Math.max(0, Math.min(1, frac)) * totalLen;
  for (let i = 0; i < pts.length - 1; i++) {
    const a = pts[i], b = pts[i + 1];
    const seg = Math.hypot(b.x - a.x, b.z - a.z);
    if (target <= seg || i === pts.length - 2) {
      const u = seg > 1e-5 ? target / seg : 0;
      const dx = b.x - a.x, dz = b.z - a.z;
      return { x: a.x + dx * u, z: a.z + dz * u, ang: Math.atan2(dz, dx) };
    }
    target -= seg;
  }
  return { x: pts[0].x, z: pts[0].z, ang: 0 };
}

// ---------------- 3D 投影标签 ----------------
function createLabelForFeature(feat) {
  const el = document.createElement('div');
  el.className = 'map-label';
  if (feat.category === 'water') el.classList.add('water');
  el.textContent = feat.shortName;
  el.style.display = 'none';
  labelsLayer.appendChild(el);
  state.labelEntries.push({
    feat,
    el,
    anchor: new THREE.Vector3(feat.center.x, Math.max(feat.height, 2) + 5.8, feat.center.z),
    estW: Math.max(44, feat.shortName.length * 12 + 16),
    vis: false,
    lastOp: '',
    lastSel: false,
    lastCourse: false,
  });
}

function createRoadLabel(feat) {
  const el = document.createElement('div');
  el.className = 'map-label';
  el.style.fontSize = '10px';
  el.style.fontWeight = '600';
  el.style.padding = '1px 6px';
  el.style.display = 'none';
  el.textContent = feat.shortName;
  labelsLayer.appendChild(el);
  state.roadLabelEntries.push({
    feat,
    el,
    anchor: new THREE.Vector3(feat.center.x, 2.2, feat.center.z),
    estW: Math.max(48, feat.shortName.length * 11 + 10),
    vis: false,
  });
}

function hideLabel(item) {
  if (item.vis) { item.el.style.display = 'none'; item.vis = false; }
}

const _proj = new THREE.Vector3();
function hideAllLabels() {
  for (const item of state.labelEntries) hideLabel(item);
  for (const rItem of state.roadLabelEntries) hideLabel(rItem);
}

function updateLabels() {
  if (!state.showLabels) {
    if (state.labelsFrameDirty || state.labelsOrderDirty) {
      hideAllLabels();
      state.labelsFrameDirty = false;
      state.labelsOrderDirty = false;
    }
    return;
  }
  if (!state.labelsFrameDirty && !state.labelsOrderDirty) return;

  if (state.labelsOrderDirty) {
    state.sortedLabelEntries = [...state.labelEntries].sort((a, b) => {
      const as = a.feat.id === state.selectedFeatureId ? 1 : 0;
      const bs = b.feat.id === state.selectedFeatureId ? 1 : 0;
      if (as !== bs) return bs - as;
      const af = state.selectedCategory && a.feat.category === state.selectedCategory ? 1 : 0;
      const bf = state.selectedCategory && b.feat.category === state.selectedCategory ? 1 : 0;
      if (af !== bf) return bf - af;
      return a.feat.priority - b.feat.priority;
    });
    state.labelsOrderDirty = false;
  }
  state.labelsFrameDirty = false;

  const camDist = camRig.radius;
  const ovDist = computeOverviewRadius(OVERVIEW_PHI);
  const w = window.innerWidth;
  const h = window.innerHeight;
  const minSy = state.immersiveMode ? 30 : 118;
  const minRoadSy = state.immersiveMode ? 36 : 126;
  const placed = [];

  for (const item of state.sortedLabelEntries) {
    const f = item.feat;
    const isSel = f.id === state.selectedFeatureId;
    const matchCat = state.selectedCategory && f.category === state.selectedCategory;
    const hasCourse = state.todayCourseIds.has(f.id);

    if (item.lastSel !== isSel) { item.el.classList.toggle('selected', isSel); item.lastSel = isSel; }
    if (item.lastCourse !== hasCourse) { item.el.classList.toggle('course', hasCourse); item.lastCourse = hasCourse; }

    const visibleByZoom =
      isSel ||
      matchCat ||
      hasCourse ||
      f.priority <= 1 ||
      (f.priority === 2 && camDist < Math.max(960, ovDist * 0.62)) ||
      (f.priority >= 3 && camDist < Math.max(560, ovDist * 0.36));

    if (!visibleByZoom) { hideLabel(item); continue; }

    _proj.copy(item.anchor).project(camera);
    if (_proj.z > 1 || _proj.z < -1) { hideLabel(item); continue; }

    const sx = (_proj.x * 0.5 + 0.5) * w;
    const sy = (-_proj.y * 0.5 + 0.5) * h;
    if (sx < 24 || sx > w - 24 || sy < minSy || sy > h - 30) { hideLabel(item); continue; }

    const estW = item.estW + (hasCourse ? 20 : 0);
    const box = { l: sx - estW * 0.5, r: sx + estW * 0.5, t: sy - 24, b: sy };
    if (!isSel && placed.some((p) => !(box.r < p.l || box.l > p.r || box.b < p.t || box.t > p.b))) {
      hideLabel(item);
      continue;
    }
    placed.push(box);

    if (!item.vis) { item.el.style.display = 'block'; item.vis = true; }
    const op = (state.selectedCategory && !matchCat && !isSel) ? '0.32' : '1';
    if (item.lastOp !== op) { item.el.style.opacity = op; item.lastOp = op; }
    item.el.style.transform = `translate3d(${(sx | 0)}px, ${(sy | 0)}px, 0) translate(-50%, -100%)`;
  }

  for (const rItem of state.roadLabelEntries) {
    if (camDist > Math.max(760, ovDist * 0.48) || state.selectedCategory) { hideLabel(rItem); continue; }
    _proj.copy(rItem.anchor).project(camera);
    if (_proj.z > 1 || _proj.z < -1) { hideLabel(rItem); continue; }
    const sx = (_proj.x * 0.5 + 0.5) * w;
    const sy = (-_proj.y * 0.5 + 0.5) * h;
    if (sx < 36 || sx > w - 36 || sy < minRoadSy || sy > h - 46) { hideLabel(rItem); continue; }
    const box = { l: sx - rItem.estW * 0.5, r: sx + rItem.estW * 0.5, t: sy - 20, b: sy };
    if (placed.some((p) => !(box.r < p.l || box.l > p.r || box.b < p.t || box.t > p.b))) { hideLabel(rItem); continue; }
    placed.push(box);
    if (!rItem.vis) { rItem.el.style.display = 'block'; rItem.el.style.opacity = '0.82'; rItem.vis = true; }
    rItem.el.style.transform = `translate3d(${(sx | 0)}px, ${(sy | 0)}px, 0) translate(-50%, -100%)`;
  }
}

// ---------------- 模拟城市三态光影切换（晴朗暖阳 / 黄金日落 / 万家灯火） ----------------
function applyLightingMode(mode) {
  const m = mode === 'sunset' ? 'sunset' : mode === 'night' ? 'night' : 'day';
  state.lightingMode = m;
  state.dark = m === 'night';
  const isNight = m === 'night';
  const isSunset = m === 'sunset';

  document.body.classList.toggle('dark', isNight);
  document.body.classList.toggle('sunset', isSunset);

  const skyColor = isNight ? 0x0F1C33 : isSunset ? 0xF4B68A : 0xC8E4FB;
  const ov = computeOverviewRadius(OVERVIEW_PHI);
  scene.background = new THREE.Color(skyColor);
  scene.fog = new THREE.Fog(skyColor, ov * 1.65, ov * 4.2);
  scene.environment = isNight ? envNight : isSunset ? envSunset : envDay;

  if (isNight) {
    hemiLight.color.setHex(0x3B5E94);
    hemiLight.groundColor.setHex(0x162033);
    hemiLight.intensity = 0.68;
    sunLight.color.setHex(0x8EB8F2);
    sunLight.intensity = 0.72;
    sunLight.position.set(340, 520, -280);
    fillLight.color.setHex(0x4D6EA3);
    fillLight.intensity = 0.34;
    renderer.toneMappingExposure = 1.18;
  } else if (isSunset) {
    hemiLight.color.setHex(0xFFD2AE);
    hemiLight.groundColor.setHex(0x6D5A60);
    hemiLight.intensity = 0.76;
    sunLight.color.setHex(0xFF984D);
    sunLight.intensity = 1.95;
    sunLight.position.set(-560, 240, 320);
    fillLight.color.setHex(0x9BAEEB);
    fillLight.intensity = 0.44;
    renderer.toneMappingExposure = 1.06;
  } else {
    hemiLight.color.setHex(0xD8F0FF);
    hemiLight.groundColor.setHex(0x8BA67D);
    hemiLight.intensity = 0.90;
    sunLight.color.setHex(0xFFF1D6);
    sunLight.intensity = 1.72;
    sunLight.position.set(420, 620, 340);
    fillLight.color.setHex(0x9EC8FF);
    fillLight.intensity = 0.38;
    renderer.toneMappingExposure = 1.12;
  }

  worldGroundMat.color.setHex(isNight ? 0x101929 : isSunset ? 0xC7B8A1 : 0xD2DFC8);
  if (campusGroundMat) campusGroundMat.color.setHex(isNight ? 0x16202E : isSunset ? 0xD1C2AC : 0xDDE5D2);
  if (campusBorderMat) campusBorderMat.color.setHex(isNight ? 0x33475E : isSunset ? 0xB09886 : 0xA9B8A3);
  if (treeCanopyMat) treeCanopyMat.color.setHex(isNight ? 0x3A5B52 : isSunset ? 0xE6D3BF : 0xFFFFFF);
  if (treeTrunkMat) treeTrunkMat.color.setHex(isNight ? 0x3D2E25 : 0x6F513B);
  if (shrubMat) shrubMat.color.setHex(isNight ? 0x3D6356 : isSunset ? 0xE8D6C3 : 0xFFFFFF);
  if (flowerBloomMat) flowerBloomMat.color.setHex(isNight ? 0x8F7E99 : 0xFFFFFF);
  if (flowerCurbMat) flowerCurbMat.color.setHex(isNight ? 0x3A4352 : isSunset ? 0xD2BEAB : 0xDCD5C7);
  if (stairStepBarMat) stairStepBarMat.color.setHex(isNight ? 0x222220 : 0x6F6A62);
  if (roadDashMat) roadDashMat.opacity = isNight ? 0.42 : 0.72;
  if (crosswalkMat) crosswalkMat.opacity = isNight ? 0.46 : 0.78;
  if (lampBulbMat) lampBulbMat.emissiveIntensity = isNight ? 2.8 : isSunset ? 1.4 : 0.1;
  if (floodBulbMat) floodBulbMat.emissiveIntensity = isNight ? 2.5 : isSunset ? 0.9 : 0.05;
  if (clockFaceMat) clockFaceMat.emissiveIntensity = isNight ? 1.4 : isSunset ? 0.7 : 0.0;
  if (roofPenthouseBodyMat) roofPenthouseBodyMat.color.setHex(isNight ? 0x3A465C : 0xECE6DC);
  if (roofPenthouseCapMat) roofPenthouseCapMat.color.setHex(isNight ? 0x52313A : 0xA6473C);
  if (solarPanelMat) solarPanelMat.color.setHex(isNight ? 0x162A48 : 0x1F3E66);
  if (acUnitMat) acUnitMat.color.setHex(isNight ? 0x455266 : 0xCBD5E1);

  for (const mat of Object.values(greenZoneMaterials)) {
    const cfg = mat.userData;
    if (cfg) mat.color.setHex(isNight ? cfg.night : isSunset ? cfg.sunset : cfg.day);
  }

  for (const [level, cfg] of Object.entries(ROAD_STYLE)) {
    const rm = state.roadMaterials[level];
    if (!rm) continue;
    rm.fill.color.setHex(isNight ? cfg.nightFill : isSunset ? cfg.sunsetFill : cfg.dayFill);
    rm.edge.color.setHex(isNight ? cfg.nightEdge : isSunset ? cfg.sunsetEdge : cfg.dayEdge);
  }

  for (const sm of state.structureMeshes) {
    const role = sm.userData?.role;
    if (role === 'brick_plaza' && sm.material) {
      sm.material.map = isNight ? stonePlazaNightTex : stonePlazaDayTex;
      sm.material.needsUpdate = true;
    } else if (role === 'stairs_polygon' && sm.material) {
      sm.material.map = isNight ? stairsNightTex : stairsDayTex;
      sm.material.needsUpdate = true;
    } else if (role === 'skywalk' && Array.isArray(sm.material)) {
      sm.material[0].color.setHex(isNight ? 0x232E3E : 0x323D4B);
      sm.material[1].color.setHex(isNight ? 0x4E89C9 : 0xDCEEFF);
    } else if (role === 'covered_roof' && sm.material) {
      sm.material.color.setHex(isNight ? 0x3C475A : isSunset ? 0xDBCCB9 : 0xE6E0D2);
    } else if (role === 'covered_col' && sm.material) {
      sm.material.color.setHex(isNight ? 0x364152 : isSunset ? 0xD2C3B0 : 0xDFD8C8);
    }
  }

  selectionRingMat.color.setHex(isNight ? 0x6BB1FF : 0x174B8E);
  refreshFeatureAppearances();
  rebuildRouteLine();
  renderer.shadowMap.needsUpdate = true;
}

function setMatOpacity(mat, opacity) {
  const needTrans = opacity < 0.99;
  if (mat.transparent !== needTrans) {
    mat.transparent = needTrans;
    mat.depthWrite = !needTrans;
    mat.needsUpdate = true;
  }
  mat.opacity = opacity;
}

function refreshFeatureAppearances() {
  const mode = state.lightingMode;
  const isNight = mode === 'night';
  const isSunset = mode === 'sunset';
  const palette = CATEGORY_COLORS[mode] || CATEGORY_COLORS.day;
  const winGlowStrength = isNight ? 1.25 : isSunset ? 0.55 : 0.0;

  for (const feat of state.features) {
    const isSel = feat.id === state.selectedFeatureId;
    const matchCat = !state.selectedCategory || feat.category === state.selectedCategory;
    const colors = palette[feat.category] || palette.service;
    const targetOpacity = isSel ? 1.0 : matchCat ? 1.0 : feat.category === 'water' ? 0.65 : 0.24;

    for (const mesh of feat.meshes) {
      const role = mesh.userData?.role;
      if (role === 'water') {
        mesh.material.color.setHex(colors.roof);
        mesh.material.opacity = Math.min(0.95, targetOpacity);
      } else if (role === 'parking') {
        mesh.material.map = isNight ? parkingNightTex : parkingDayTex;
        mesh.material.opacity = targetOpacity;
        mesh.material.needsUpdate = true;
      } else if (role === 'field') {
        mesh.material.map = isNight ? fieldNightTex : fieldDayTex;
        mesh.material.opacity = targetOpacity;
        mesh.material.needsUpdate = true;
      } else if (role === 'plaza') {
        mesh.material.map = isNight ? dreamPlazaNightTex : dreamPlazaDayTex;
        mesh.material.color.setHex(isSel ? colors.accent : 0xFFFFFF);
        mesh.material.opacity = targetOpacity;
        mesh.material.needsUpdate = true;
      } else if (
        role === 'stadium' ||
        role === 'tennis_ten' ||
        role === 'north_sports_complex' ||
        role === 'lit_basketball_grid'
      ) {
        mesh.material.map = resolveSportsTexture(role, isNight);
        mesh.material.opacity = targetOpacity;
        mesh.material.emissive?.setHex(isSel ? colors.accent : (isNight && role === 'lit_basketball_grid' ? 0x16293F : 0x000000));
        if (mesh.material.emissiveIntensity !== undefined) {
          mesh.material.emissiveIntensity = isSel ? 0.28 : (isNight && role === 'lit_basketball_grid' ? 0.35 : 0);
        }
        mesh.material.needsUpdate = true;
      } else if (role === 'piloti' && Array.isArray(mesh.material)) {
        const pm = mesh.material[0];
        pm.color.setHex(isSel ? colors.accent : (isNight ? 0x566278 : 0xFFFFFF));
        pm.emissiveIntensity = isNight ? 0.95 : isSunset ? 0.40 : 0.0;
        setMatOpacity(pm, targetOpacity);
      } else if (role === 'grandstand') {
        mesh.material.color.setHex(isSel ? colors.accent : (isNight ? 0x394558 : mesh.userData.baseHex));
        setMatOpacity(mesh.material, targetOpacity);
      } else if (role === 'axis_red_tower') {
        mesh.material.color.setHex(isSel ? colors.accent : (isNight ? 0x4E292E : isSunset ? 0x8D3428 : 0x92392D));
        setMatOpacity(mesh.material, targetOpacity);
      } else if (role === 'clock_shaft' && Array.isArray(mesh.material)) {
        mesh.material.forEach((mm) => {
          if (mm.emissiveMap) {
            mm.emissiveIntensity = winGlowStrength;
            mm.color.setHex(isSel ? colors.accent : (isNight ? 0x614A52 : 0xFFFFFF));
          } else {
            mm.color.setHex(isSel ? colors.accent : (isNight ? 0x4E2A2F : 0x8F362B));
          }
          setMatOpacity(mm, targetOpacity);
        });
      } else if (role === 'clock_belfry' && Array.isArray(mesh.material)) {
        mesh.material.forEach((mm) => {
          if (mm !== clockFaceMat) mm.color.setHex(isSel ? colors.accent : (isNight ? 0x4E2A2F : 0x8F362B));
        });
      } else if (role === 'clock_brick') {
        mesh.material.color.setHex(isSel ? colors.accent : (isNight ? 0x4E2A2F : 0x8F362B));
        setMatOpacity(mesh.material, targetOpacity);
      } else if (role === 'clock_needle') {
        mesh.material.color.setHex(0xE2E8F0);
        setMatOpacity(mesh.material, targetOpacity);
      } else if (role === 'gym_arch') {
        mesh.material.color.setHex(isSel ? colors.accent : (isNight ? 0x3B4F66 : 0xEAF1F8));
        setMatOpacity(mesh.material, targetOpacity);
      } else if (role === 'gate_pillar' || role === 'gate_roof') {
        mesh.material.color.setHex(isSel ? colors.accent : (role === 'gate_roof' ? colors.roof : colors.wall));
        setMatOpacity(mesh.material, targetOpacity);
      } else if (Array.isArray(mesh.material)) {
        const [roofMat, wallMat] = mesh.material;
        const isEnt = role === 'dorm_entrance';
        const isDormMain = feat.stiltedGround && !isEnt;
        const isGym = role === 'gym';
        const isPhotoWall = role === 'main_teaching' || role === 'red_brick_academic' || role === 'library';

        let normalRoof = colors.roof;
        if (isGym) normalRoof = isNight ? 0x33475C : 0xE5EDF5;
        else if (isDormMain) normalRoof = isNight ? 0x303B4E : isSunset ? 0xCFC8C2 : 0xD8DDE3;
        else if (isPhotoWall && mesh.userData.baseRoofHex) {
          normalRoof = isNight ? colors.roof : mesh.userData.baseRoofHex;
        }

        roofMat.color.setHex(isSel ? colors.accent : normalRoof);
        roofMat.emissive.setHex(isSel ? colors.accent : (state.selectedCategory && matchCat ? colors.accent : 0x000000));
        roofMat.emissiveIntensity = isSel ? 0.35 : (state.selectedCategory && matchCat ? 0.16 : 0.0);
        setMatOpacity(roofMat, targetOpacity);

        const normalWall = isPhotoWall
          ? (isNight ? 0x5B6678 : isSunset ? 0xF5E3D3 : 0xFFFFFF)
          : colors.wall;
        wallMat.color.setHex(isSel ? colors.accent : normalWall);
        if (isSel) {
          wallMat.emissive.setHex(colors.accent);
          wallMat.emissiveIntensity = 0.25;
        } else {
          wallMat.emissive.setHex(0xFFCE70);
          wallMat.emissiveIntensity = winGlowStrength;
        }
        setMatOpacity(wallMat, targetOpacity);
      } else if (mesh.material) {
        mesh.material.color.setHex(isSel ? colors.accent : colors.wall);
        setMatOpacity(mesh.material, targetOpacity);
      }
    }
  }

  const selFeat = state.selectedFeatureId ? state.featureMap.get(state.selectedFeatureId) : null;
  if (selFeat) {
    const span = Math.max(selFeat.maxX - selFeat.minX, selFeat.maxZ - selFeat.minZ, 24);
    const radiusScale = Math.max(1.2, (span * 0.62) / 13.5);
    selectionRingGroup.position.set(selFeat.center.x, 0, selFeat.center.z);
    selectionRingGroup.scale.set(radiusScale, 1, radiusScale);
    selectionRingGroup.visible = true;
  } else {
    selectionRingGroup.visible = false;
  }
}

function rebuildTodayCoursePins() {
  while (coursePinsGroup.children.length > 0) {
    const child = coursePinsGroup.children.pop();
    child.geometry?.dispose?.();
    child.material?.dispose?.();
  }
  const pinGeom = new THREE.OctahedronGeometry(4.2, 0);
  const pinMat = new THREE.MeshStandardMaterial({
    color: 0xFF5C40,
    emissive: 0xFF4526,
    emissiveIntensity: 0.45,
    roughness: 0.25,
  });

  for (const id of state.todayCourseIds) {
    const feat = state.featureMap.get(id);
    if (!feat) continue;
    const pin = new THREE.Mesh(pinGeom, pinMat);
    const baseY = Math.max(feat.height, 4) + 12;
    pin.position.set(feat.center.x, baseY, feat.center.z);
    pin.userData = { baseY };
    coursePinsGroup.add(pin);
  }
}

function rebuildRouteLine() {
  while (routeGroup.children.length > 0) {
    const child = routeGroup.children.pop();
    child.geometry?.dispose?.();
    child.material?.dispose?.();
  }
  routeCurveObj = null;
  routeRunnerOrb = null;

  const pts = state.routeWaypoints;
  if (!pts || pts.length < 2) return;

  const routeColor = state.dark ? 0x5CA8FF : 0x174B8E;
  const glowColor = state.dark ? 0x99CCFF : 0x2B86FF;

  let curve;
  if (state.routeAlongRoad && pts.length >= 2) {
    const vecs = pts.map((p) => new THREE.Vector3(p.x, 1.55, p.z));
    curve = new THREE.CatmullRomCurve3(vecs, false, 'centripetal', 0.12);
  } else {
    const a = new THREE.Vector3(pts[0].x, 3.0, pts[0].z);
    const b = new THREE.Vector3(pts[pts.length - 1].x, 5.0, pts[pts.length - 1].z);
    const dist = a.distanceTo(b);
    const mid = new THREE.Vector3((a.x + b.x) / 2, Math.min(48, Math.max(14, dist * 0.12)), (a.z + b.z) / 2);
    curve = new THREE.QuadraticBezierCurve3(a, mid, b);
  }

  routeCurveObj = curve;
  const segCount = Math.max(32, pts.length * 10);
  routeGroup.add(new THREE.Mesh(
    new THREE.TubeGeometry(curve, segCount, 1.55, 8, false),
    new THREE.MeshBasicMaterial({ color: routeColor, transparent: true, opacity: 0.92 })
  ));
  routeGroup.add(new THREE.Mesh(
    new THREE.TubeGeometry(curve, segCount, 2.7, 8, false),
    new THREE.MeshBasicMaterial({ color: glowColor, transparent: true, opacity: 0.25, depthWrite: false })
  ));

  routeRunnerOrb = new THREE.Mesh(
    new THREE.SphereGeometry(2.8, 16, 16),
    new THREE.MeshBasicMaterial({ color: 0xFFFFFF })
  );
  routeGroup.add(routeRunnerOrb);
}

// ---------------- 相机平滑飞行动画 ----------------
function flyCameraTo(targetPos, radius, phi, theta, durationMs = 540) {
  camRig.velX = 0;
  camRig.velZ = 0;
  state.cameraAnim = {
    startTime: performance.now(),
    duration: durationMs,
    fromTarget: camRig.target.clone(),
    toTarget: new THREE.Vector3(targetPos.x, 0, targetPos.z),
    fromRadius: camRig.radius,
    toRadius: THREE.MathUtils.clamp(radius, MIN_RADIUS, camRig.maxRadius),
    fromPhi: camRig.phi,
    toPhi: THREE.MathUtils.clamp(phi, MIN_PHI, MAX_PHI),
    fromTheta: camRig.theta,
    toTheta: theta,
  };
}

function resetCameraOverview(animate = true) {
  const c = state.campusCenter;
  const ovRadius = updateCameraBoundsForViewport();
  const target = new THREE.Vector3(c.x, 0, c.z);
  const phi = OVERVIEW_PHI;
  const theta = 0.06;
  if (animate) {
    flyCameraTo(target, ovRadius, phi, theta, 600);
  } else {
    state.cameraAnim = null;
    camRig.velX = 0;
    camRig.velZ = 0;
    camRig.goalTarget.copy(target);
    camRig.goalRadius = ovRadius;
    camRig.goalPhi = phi;
    camRig.goalTheta = theta;
    syncCameraFromRig(true);
  }
}

function focusOnPoint(x, z, distance = 250) {
  const target = new THREE.Vector3(x, 0, z);
  const targetPhi = THREE.MathUtils.clamp(camRig.phi, 0.72, 1.05);
  flyCameraTo(target, distance, targetPhi, camRig.theta, 500);
}

// ---------------- 高德式零延迟原生 Touch 手势 + 惯性滑行 + 鼠标支持 ----------------
const raycaster = new THREE.Raycaster();
const pointerNdc = new THREE.Vector2();
const groundPlane = new THREE.Plane(new THREE.Vector3(0, 1, 0), 0);
const scratchCam = new THREE.PerspectiveCamera(42, 1, 10, 6800);
const scratchRay = new THREE.Raycaster();
const scratchNdc = new THREE.Vector2();

function groundPointAtScreen(clientX, clientY, target, radius, phi, theta) {
  const rect = renderer.domElement.getBoundingClientRect();
  if (rect.width <= 0 || rect.height <= 0) return null;
  scratchCam.fov = camera.fov;
  scratchCam.aspect = camera.aspect;
  scratchCam.near = camera.near;
  scratchCam.far = camera.far;
  scratchCam.updateProjectionMatrix();

  const sinPhi = Math.sin(phi);
  scratchCam.position.set(
    target.x + radius * sinPhi * Math.sin(theta),
    target.y + radius * Math.cos(phi),
    target.z + radius * sinPhi * Math.cos(theta)
  );
  scratchCam.lookAt(target);
  scratchCam.updateMatrixWorld(true);

  scratchNdc.x = ((clientX - rect.left) / rect.width) * 2 - 1;
  scratchNdc.y = -((clientY - rect.top) / rect.height) * 2 + 1;
  scratchRay.setFromCamera(scratchNdc, scratchCam);
  if (Math.abs(scratchRay.ray.direction.y) < 0.08) return null;
  const hit = new THREE.Vector3();
  if (!scratchRay.ray.intersectPlane(groundPlane, hit)) return null;
  if (hit.distanceTo(target) > Math.max(3200, radius * 2.5)) return null;
  return hit;
}

let touchMode = 'none';
let singleDownX = 0, singleDownY = 0, singleDownTime = 0;
let singlePrevX = 0, singlePrevY = 0;
let singleMoved = false;
let longPressFired = false;
let longPressTimer = null;
let prevPinch = null;
let gestureHadMultiTouch = false;

function clearLongPress() {
  if (longPressTimer) { clearTimeout(longPressTimer); longPressTimer = null; }
}

function setNdc(clientX, clientY) {
  const rect = renderer.domElement.getBoundingClientRect();
  pointerNdc.x = ((clientX - rect.left) / rect.width) * 2 - 1;
  pointerNdc.y = -((clientY - rect.top) / rect.height) * 2 + 1;
}

function cancelCameraTourByGesture() {
  if (state.tourMode === 'orbit' || state.tourMode === 'drone_tour' || state.tourMode === 'shuttle_chase') {
    state.tourMode = 'none';
    window.AndroidBridge?.onTourModeChanged?.('none');
  } else if (state.tourMode === 'timelapse') {
    tourState.timelapseAutoOrbit = false;
  }
}

function triggerTapAt(clientX, clientY) {
  if (state.immersiveMode) {
    window.AndroidBridge?.onImmersiveTap?.();
    return;
  }
  setNdc(clientX, clientY);
  raycaster.setFromCamera(pointerNdc, camera);
  const hits = raycaster.intersectObjects(state.buildingMeshes, false);
  const hitId = hits.length > 0 ? hits[0].object.userData?.featureId : null;
  window.AndroidBridge?.onFeatureSelected?.(hitId || '');
}

function triggerLongPressAt(clientX, clientY) {
  if (state.immersiveMode) return;
  setNdc(clientX, clientY);
  raycaster.setFromCamera(pointerNdc, camera);
  const hitPoint = new THREE.Vector3();
  if (raycaster.ray.intersectPlane(groundPlane, hitPoint)) {
    window.AndroidBridge?.onMapLongPress?.(hitPoint.x, hitPoint.z);
  }
}

function pinchFromTouchList(touches) {
  const a = touches[0], b = touches[1];
  return {
    dist: Math.max(1, Math.hypot(b.clientX - a.clientX, b.clientY - a.clientY)),
    angle: Math.atan2(b.clientY - a.clientY, b.clientX - a.clientX),
    midX: (a.clientX + b.clientX) * 0.5,
    midY: (a.clientY + b.clientY) * 0.5,
  };
}

function wrapDeltaAngle(d) {
  while (d > Math.PI) d -= Math.PI * 2;
  while (d < -Math.PI) d += Math.PI * 2;
  return d;
}

renderer.domElement.addEventListener('contextmenu', (e) => e.preventDefault());

renderer.domElement.addEventListener('touchstart', (e) => {
  e.preventDefault();
  if (!state.immersiveMode || state.tourMode === 'none') {
    state.cameraAnim = null;
    camRig.interacting = true;
  }
  camRig.velX = 0;
  camRig.velZ = 0;

  if (e.touches.length === 1) {
    const t = e.touches[0];
    touchMode = 'single';
    gestureHadMultiTouch = false;
    singleDownX = singlePrevX = t.clientX;
    singleDownY = singlePrevY = t.clientY;
    singleDownTime = performance.now();
    singleMoved = false;
    longPressFired = false;
    prevPinch = null;

    clearLongPress();
    if (!state.immersiveMode) {
      longPressTimer = setTimeout(() => {
        if (!singleMoved && touchMode === 'single') {
          longPressFired = true;
          triggerLongPressAt(singleDownX, singleDownY);
        }
      }, 520);
    }
  } else if (e.touches.length >= 2) {
    touchMode = 'pinch';
    gestureHadMultiTouch = true;
    singleMoved = true;
    state.cameraAnim = null;
    camRig.interacting = true;
    cancelCameraTourByGesture();
    clearLongPress();
    prevPinch = pinchFromTouchList(e.touches);
  }
}, { passive: false });

renderer.domElement.addEventListener('touchmove', (e) => {
  e.preventDefault();
  if (e.touches.length === 1 && touchMode === 'single') {
    const t = e.touches[0];
    const dx = t.clientX - singlePrevX;
    const dy = t.clientY - singlePrevY;
    singlePrevX = t.clientX;
    singlePrevY = t.clientY;

    if (!singleMoved && Math.hypot(t.clientX - singleDownX, t.clientY - singleDownY) > 6) {
      singleMoved = true;
      state.cameraAnim = null;
      camRig.interacting = true;
      cancelCameraTourByGesture();
      clearLongPress();
    }
    if (singleMoved) {
      const pBefore = groundPointAtScreen(singlePrevX - dx, singlePrevY - dy, camRig.goalTarget, camRig.goalRadius, camRig.goalPhi, camRig.goalTheta);
      const pAfter = groundPointAtScreen(singlePrevX, singlePrevY, camRig.goalTarget, camRig.goalRadius, camRig.goalPhi, camRig.goalTheta);
      if (pBefore && pAfter && pBefore.distanceTo(pAfter) < 280) {
        const wx = pBefore.x - pAfter.x;
        const wz = pBefore.z - pAfter.z;
        camRig.goalTarget.x += wx;
        camRig.goalTarget.z += wz;
        clampGoalTarget();
        camRig.velX = camRig.velX * 0.45 + wx * 0.55;
        camRig.velZ = camRig.velZ * 0.45 + wz * 0.55;
      } else {
        panRigByScreenDelta(dx, dy, true);
      }
    }
  } else if (e.touches.length >= 2) {
    touchMode = 'pinch';
    gestureHadMultiTouch = true;
    clearLongPress();
    const cur = pinchFromTouchList(e.touches);
    if (prevPinch) {
      const midDx = cur.midX - prevPinch.midX;
      const midDy = cur.midY - prevPinch.midY;
      const distRatio = prevPinch.dist / cur.dist;
      const dAngle = wrapDeltaAngle(cur.angle - prevPinch.angle);
      const dDistAbs = Math.abs(cur.dist - prevPinch.dist);

      const anchorBefore = groundPointAtScreen(
        prevPinch.midX, prevPinch.midY,
        camRig.goalTarget, camRig.goalRadius, camRig.goalPhi, camRig.goalTheta
      );

      if (dDistAbs > 0.25) {
        camRig.goalRadius = THREE.MathUtils.clamp(camRig.goalRadius * distRatio, MIN_RADIUS, camRig.maxRadius);
      }
      if (Math.abs(dAngle) > 0.002) {
        camRig.goalTheta += dAngle;
      }
      const isVerticalTilt =
        Math.abs(midDy) > Math.abs(midDx) * 1.8 &&
        dDistAbs < 2.2 &&
        Math.abs(dAngle) < 0.018;
      if (isVerticalTilt) {
        camRig.goalPhi = THREE.MathUtils.clamp(camRig.goalPhi - midDy * 0.0048, MIN_PHI, MAX_PHI);
      } else if (anchorBefore) {
        const anchorAfter = groundPointAtScreen(
          cur.midX, cur.midY,
          camRig.goalTarget, camRig.goalRadius, camRig.goalPhi, camRig.goalTheta
        );
        if (anchorAfter && anchorBefore.distanceTo(anchorAfter) < 600) {
          camRig.goalTarget.x += (anchorBefore.x - anchorAfter.x);
          camRig.goalTarget.z += (anchorBefore.z - anchorAfter.z);
          clampGoalTarget();
        } else {
          panRigByScreenDelta(midDx, midDy, false);
        }
      } else {
        panRigByScreenDelta(midDx, midDy, false);
      }
    }
    prevPinch = cur;
  }
}, { passive: false });

function handleTouchEnd(e) {
  e.preventDefault();
  clearLongPress();
  if (e.touches.length === 0) {
    const wasTap =
      touchMode === 'single' &&
      !gestureHadMultiTouch &&
      !singleMoved &&
      !longPressFired &&
      (performance.now() - singleDownTime) < 340;
    const tapX = singlePrevX, tapY = singlePrevY;
    touchMode = 'none';
    prevPinch = null;
    camRig.interacting = false;
    if (wasTap) {
      camRig.velX = 0;
      camRig.velZ = 0;
      triggerTapAt(tapX, tapY);
    }
  } else if (e.touches.length === 1) {
    const t = e.touches[0];
    touchMode = 'single';
    singlePrevX = t.clientX;
    singlePrevY = t.clientY;
    singleMoved = true;
    prevPinch = null;
    camRig.velX = 0;
    camRig.velZ = 0;
  } else {
    prevPinch = pinchFromTouchList(e.touches);
  }
}

renderer.domElement.addEventListener('touchend', handleTouchEnd, { passive: false });
renderer.domElement.addEventListener('touchcancel', handleTouchEnd, { passive: false });

let mouseDown = false, mouseButton = 0, mouseMoved = false;
let mousePrevX = 0, mousePrevY = 0, mouseDownX = 0, mouseDownY = 0, mouseDownTime = 0;

renderer.domElement.addEventListener('mousedown', (e) => {
  if (!state.immersiveMode || state.tourMode === 'none') {
    state.cameraAnim = null;
    camRig.interacting = true;
  }
  mouseDown = true;
  mouseButton = e.button;
  mouseMoved = false;
  mouseDownX = mousePrevX = e.clientX;
  mouseDownY = mousePrevY = e.clientY;
  mouseDownTime = performance.now();
  camRig.velX = 0;
  camRig.velZ = 0;
});

window.addEventListener('mousemove', (e) => {
  if (!mouseDown) return;
  const dx = e.clientX - mousePrevX;
  const dy = e.clientY - mousePrevY;
  mousePrevX = e.clientX;
  mousePrevY = e.clientY;
  if (!mouseMoved && Math.hypot(e.clientX - mouseDownX, e.clientY - mouseDownY) > 5) {
    mouseMoved = true;
    state.cameraAnim = null;
    camRig.interacting = true;
    cancelCameraTourByGesture();
  }
  if (!mouseMoved) return;
  if (mouseButton === 2 || e.shiftKey) {
    camRig.goalTheta -= dx * 0.0065;
    camRig.goalPhi = THREE.MathUtils.clamp(camRig.goalPhi - dy * 0.005, MIN_PHI, MAX_PHI);
  } else {
    panRigByScreenDelta(dx, dy, true);
  }
});

window.addEventListener('mouseup', (e) => {
  if (!mouseDown) return;
  mouseDown = false;
  camRig.interacting = false;
  if (!mouseMoved && mouseButton === 0 && (performance.now() - mouseDownTime) < 340) {
    triggerTapAt(e.clientX, e.clientY);
  }
});

renderer.domElement.addEventListener('wheel', (e) => {
  e.preventDefault();
  state.cameraAnim = null;
  cancelCameraTourByGesture();
  const factor = e.deltaY > 0 ? 1.12 : 0.89;
  camRig.goalRadius = THREE.MathUtils.clamp(camRig.goalRadius * factor, MIN_RADIUS, camRig.maxRadius);
}, { passive: false });

// ---------------- 沉浸式电影级校园漫游引擎 ----------------
const tourState = {
  elapsed: 0,
  // 电影航拍状态
  stops: [],
  stopIdx: 0,
  phase: 'fly', // 'fly' | 'dwell'
  phaseTime: 0,
  fromTarget: new THREE.Vector3(),
  fromRadius: 600,
  fromPhi: 0.95,
  fromTheta: 0,
  // 24h 光影延时状态
  timelapseHour: 6.0,
  timelapseShadowTimer: 0,
  timelapseBand: '',
  timelapseAutoOrbit: true,
  lastCaptionKey: '',
  // 校巴跟拍状态
  chaseCar: null,
};

const _tlSky = new THREE.Color();
const _tlSun = new THREE.Color();
const _tlHemiTop = new THREE.Color();
const _tlHemiBot = new THREE.Color();
const _tlFill = new THREE.Color();
const _tlWorldGround = new THREE.Color();
const _tlCampusGround = new THREE.Color();
const _tlC1 = new THREE.Color();
const _tlC2 = new THREE.Color();

const TIMELAPSE_KEYS = [
  { h: 0.0,  sky: 0x0F1C33, sun: 0x8EB8F2, sunI: 0.68, hTop: 0x3B5E94, hBot: 0x162033, hI: 0.66, fill: 0x4D6EA3, fillI: 0.34, exp: 1.18, wGnd: 0x101929, cGnd: 0x16202E, win: 1.30, lamp: 2.8, clock: 1.45 },
  { h: 5.0,  sky: 0x1B2B4B, sun: 0xA8BCE8, sunI: 0.65, hTop: 0x526E9F, hBot: 0x222D40, hI: 0.68, fill: 0x5E7CB0, fillI: 0.35, exp: 1.14, wGnd: 0x1D283A, cGnd: 0x243145, win: 1.05, lamp: 2.2, clock: 1.10 },
  { h: 6.5,  sky: 0xF3B78E, sun: 0xFFAD66, sunI: 1.55, hTop: 0xFFD9BA, hBot: 0x7A686B, hI: 0.78, fill: 0x99B4EB, fillI: 0.42, exp: 1.07, wGnd: 0xC6B7A0, cGnd: 0xD2C3AD, win: 0.35, lamp: 0.9, clock: 0.45 },
  { h: 9.0,  sky: 0xC3E2FA, sun: 0xFFF2D9, sunI: 1.68, hTop: 0xD8F0FF, hBot: 0x8BA67D, hI: 0.88, fill: 0x9EC8FF, fillI: 0.38, exp: 1.11, wGnd: 0xD0DEC6, cGnd: 0xDCE5D1, win: 0.0,  lamp: 0.08, clock: 0.0 },
  { h: 13.0, sky: 0xC8E4FB, sun: 0xFFF4DE, sunI: 1.76, hTop: 0xDCF2FF, hBot: 0x8FA980, hI: 0.92, fill: 0xA2CCFF, fillI: 0.40, exp: 1.13, wGnd: 0xD2DFC8, cGnd: 0xDDE5D2, win: 0.0,  lamp: 0.05, clock: 0.0 },
  { h: 16.2, sky: 0xD9DFF0, sun: 0xFFD29E, sunI: 1.78, hTop: 0xFFE3C9, hBot: 0x827A72, hI: 0.84, fill: 0x9CBCEB, fillI: 0.40, exp: 1.10, wGnd: 0xCCC5B1, cGnd: 0xD8D0BD, win: 0.12, lamp: 0.25, clock: 0.15 },
  { h: 17.8, sky: 0xF4A978, sun: 0xFF8C42, sunI: 1.98, hTop: 0xFFCBA6, hBot: 0x6B565E, hI: 0.76, fill: 0x96ACE8, fillI: 0.44, exp: 1.05, wGnd: 0xC5B39B, cGnd: 0xCFC0A9, win: 0.65, lamp: 1.55, clock: 0.80 },
  { h: 19.3, sky: 0x25385E, sun: 0x7E9FD9, sunI: 0.82, hTop: 0x4E6A9E, hBot: 0x202A3E, hI: 0.68, fill: 0x5775AD, fillI: 0.36, exp: 1.14, wGnd: 0x1A2438, cGnd: 0x202B40, win: 1.15, lamp: 2.5, clock: 1.25 },
  { h: 21.5, sky: 0x0F1C33, sun: 0x8EB8F2, sunI: 0.72, hTop: 0x3B5E94, hBot: 0x162033, hI: 0.68, fill: 0x4D6EA3, fillI: 0.34, exp: 1.18, wGnd: 0x101929, cGnd: 0x16202E, win: 1.32, lamp: 2.85, clock: 1.45 },
  { h: 24.0, sky: 0x0F1C33, sun: 0x8EB8F2, sunI: 0.68, hTop: 0x3B5E94, hBot: 0x162033, hI: 0.66, fill: 0x4D6EA3, fillI: 0.34, exp: 1.18, wGnd: 0x101929, cGnd: 0x16202E, win: 1.30, lamp: 2.8, clock: 1.45 },
];

function emitTourCaption(title, subtitle) {
  const key = `${title}|${subtitle}`;
  if (tourState.lastCaptionKey === key) return;
  tourState.lastCaptionKey = key;
  window.AndroidBridge?.onTourCaption?.(title, subtitle);
}

function getFeatureCenterOrFallback(ids, fallback) {
  const arr = Array.isArray(ids) ? ids : [ids];
  let sx = 0, sz = 0, cnt = 0;
  for (const id of arr) {
    const f = state.featureMap.get(id);
    if (f) { sx += f.center.x; sz += f.center.z; cnt++; }
  }
  if (cnt > 0) return { x: sx / cnt, z: sz / cnt };
  return { x: fallback.x, z: fallback.z };
}

function buildDroneTourStops() {
  const c = state.campusCenter;
  return [
    {
      title: '南大门 · 启程',
      subtitle: '新余学院南大门 · 步入微缩实景校园',
      pos: getFeatureCenterOrFallback(['south_gate'], c),
      radius: 215,
      phi: 1.07,
      thetaStart: -0.28,
      thetaSweep: 0.56,
      flyDur: 2.6,
      dwellDur: 4.8,
    },
    {
      title: '主教学楼中轴 · 礼序空间',
      subtitle: '米白长窗教学楼、红砖轴线塔与空中连廊',
      pos: getFeatureCenterOrFallback(['main_a', 'main_b', 'admin_building'], c),
      radius: 270,
      phi: 0.99,
      thetaStart: 0.24,
      thetaSweep: 0.68,
      flyDur: 2.8,
      dwellDur: 5.4,
    },
    {
      title: '天鹅湖畔 · 滨水看台',
      subtitle: '碧波微澜与三层石阶观景看台',
      pos: getFeatureCenterOrFallback(['swan_lake', 'lake_grandstand'], c),
      radius: 225,
      phi: 1.08,
      thetaStart: -0.52,
      thetaSweep: 0.78,
      flyDur: 2.6,
      dwellDur: 5.2,
    },
    {
      title: '图书馆钟楼 · 校园天际线',
      subtitle: '巍峨红砖钟楼直耸云霄 · 新余学院标志性建筑',
      pos: getFeatureCenterOrFallback(['library_clock_tower'], c),
      radius: 215,
      phi: 1.15,
      thetaStart: 0.25,
      thetaSweep: 1.25,
      flyDur: 2.9,
      dwellDur: 6.4,
    },
    {
      title: '理科院区 · 红砖书院',
      subtitle: '深红砖墙配米白女儿墙 · 格调典雅的理工组团',
      pos: getFeatureCenterOrFallback(['sci_b', 'sci_c'], c),
      radius: 255,
      phi: 1.01,
      thetaStart: -0.64,
      thetaSweep: 0.74,
      flyDur: 2.7,
      dwellDur: 5.0,
    },
    {
      title: '雁栖湖与生活区 · 青春烟火',
      subtitle: '一食堂、美食街与学生公寓组团',
      pos: getFeatureCenterOrFallback(['yanqi_lake', 'canteen_1'], c),
      radius: 295,
      phi: 0.96,
      thetaStart: 0.55,
      thetaSweep: 0.72,
      flyDur: 2.9,
      dwellDur: 5.2,
    },
    {
      title: '云端鸟瞰 · 校园全景',
      subtitle: '俯瞰新余学院全貌 · 处处皆风景',
      pos: { x: c.x, z: c.z },
      radius: -1, // 动态使用横屏全景半径
      phi: 0.92,
      thetaStart: 0.08,
      thetaSweep: 0.88,
      flyDur: 3.1,
      dwellDur: 5.8,
    },
  ];
}

function captureDroneFromCam() {
  tourState.fromTarget.copy(camRig.target);
  tourState.fromRadius = camRig.radius;
  tourState.fromPhi = camRig.phi;
  tourState.fromTheta = camRig.theta;
}

function applyTimelapseWindowGlow(winStrength, lampStrength, clockStrength) {
  if (lampBulbMat) lampBulbMat.emissiveIntensity = lampStrength;
  if (floodBulbMat) floodBulbMat.emissiveIntensity = lampStrength * 0.88;
  if (clockFaceMat) clockFaceMat.emissiveIntensity = clockStrength;
  for (const feat of state.features) {
    for (const mesh of feat.meshes) {
      const role = mesh.userData?.role;
      if (role === 'piloti' && Array.isArray(mesh.material)) {
        mesh.material[0].emissiveIntensity = winStrength * 0.75;
      } else if (role === 'clock_shaft' && Array.isArray(mesh.material)) {
        for (const mm of mesh.material) {
          if (mm.emissiveMap) mm.emissiveIntensity = winStrength;
        }
      } else if (Array.isArray(mesh.material) && mesh.material.length >= 2) {
        const wallMat = mesh.material[1];
        if (wallMat && wallMat.emissive && feat.id !== state.selectedFeatureId) {
          wallMat.emissive.setHex(0xFFCE70);
          wallMat.emissiveIntensity = winStrength;
        }
      }
    }
  }
}

function updateTimelapseLighting(dt) {
  tourState.timelapseHour = (tourState.timelapseHour + dt * 0.86) % 24.0;
  const h = tourState.timelapseHour;

  // 在跨越昼/暮/夜三大分段时刷新一次离散贴图（水面/道路/广场/球场）
  const band = (h >= 19.0 || h < 5.7) ? 'night' : (h >= 16.8 || h < 7.1) ? 'sunset' : 'day';
  if (band !== tourState.timelapseBand) {
    tourState.timelapseBand = band;
    const savedMode = state.lightingMode;
    applyLightingMode(band);
    state.lightingMode = savedMode;
  }

  let k0 = TIMELAPSE_KEYS[0];
  let k1 = TIMELAPSE_KEYS[TIMELAPSE_KEYS.length - 1];
  for (let i = 0; i < TIMELAPSE_KEYS.length - 1; i++) {
    if (h >= TIMELAPSE_KEYS[i].h && h <= TIMELAPSE_KEYS[i + 1].h) {
      k0 = TIMELAPSE_KEYS[i];
      k1 = TIMELAPSE_KEYS[i + 1];
      break;
    }
  }
  const span = Math.max(0.001, k1.h - k0.h);
  const f = THREE.MathUtils.clamp((h - k0.h) / span, 0, 1);

  _tlC1.setHex(k0.sky); _tlC2.setHex(k1.sky); _tlSky.lerpColors(_tlC1, _tlC2, f);
  if (scene.background && scene.background.isColor) scene.background.copy(_tlSky);
  if (scene.fog && scene.fog.isFog) scene.fog.color.copy(_tlSky);

  _tlC1.setHex(k0.sun); _tlC2.setHex(k1.sun); _tlSun.lerpColors(_tlC1, _tlC2, f);
  sunLight.color.copy(_tlSun);
  sunLight.intensity = THREE.MathUtils.lerp(k0.sunI, k1.sunI, f);

  _tlC1.setHex(k0.hTop); _tlC2.setHex(k1.hTop); _tlHemiTop.lerpColors(_tlC1, _tlC2, f);
  _tlC1.setHex(k0.hBot); _tlC2.setHex(k1.hBot); _tlHemiBot.lerpColors(_tlC1, _tlC2, f);
  hemiLight.color.copy(_tlHemiTop);
  hemiLight.groundColor.copy(_tlHemiBot);
  hemiLight.intensity = THREE.MathUtils.lerp(k0.hI, k1.hI, f);

  _tlC1.setHex(k0.fill); _tlC2.setHex(k1.fill); _tlFill.lerpColors(_tlC1, _tlC2, f);
  fillLight.color.copy(_tlFill);
  fillLight.intensity = THREE.MathUtils.lerp(k0.fillI, k1.fillI, f);

  renderer.toneMappingExposure = THREE.MathUtils.lerp(k0.exp, k1.exp, f);

  _tlC1.setHex(k0.wGnd); _tlC2.setHex(k1.wGnd); _tlWorldGround.lerpColors(_tlC1, _tlC2, f);
  worldGroundMat.color.copy(_tlWorldGround);
  if (campusGroundMat) {
    _tlC1.setHex(k0.cGnd); _tlC2.setHex(k1.cGnd); _tlCampusGround.lerpColors(_tlC1, _tlC2, f);
    campusGroundMat.color.copy(_tlCampusGround);
  }

  // 太阳弧线运动（白天 05:30~18:45 东升西落，夜晚柔和月光高悬）
  if (h >= 5.5 && h <= 18.75) {
    const dayP = (h - 5.5) / 13.25; // 0=东升, 0.5=正午, 1=西落
    const ang = dayP * Math.PI;
    const sunX = Math.cos(ang) * 620;
    const sunY = Math.max(150, Math.sin(ang) * 680);
    const sunZ = 220 + Math.sin(ang) * 140;
    sunLight.position.set(sunX, sunY, sunZ);
  } else {
    sunLight.position.set(340, 520, -280);
  }

  const winGlow = THREE.MathUtils.lerp(k0.win, k1.win, f);
  const lampGlow = THREE.MathUtils.lerp(k0.lamp, k1.lamp, f);
  const clockGlow = THREE.MathUtils.lerp(k0.clock, k1.clock, f);
  applyTimelapseWindowGlow(winGlow, lampGlow, clockGlow);

  // 节流刷新阴影贴图（每 0.32s 重烘一次，既有动态掠影又保持移动端 60fps）
  tourState.timelapseShadowTimer += dt;
  if (tourState.timelapseShadowTimer >= 0.32) {
    tourState.timelapseShadowTimer = 0;
    renderer.shadowMap.needsUpdate = true;
  }

  // 生成每 15 分钟步进的诗意时间字幕
  const totalQ = Math.floor(h * 4);
  const dispH = Math.floor(totalQ / 4) % 24;
  const dispM = (totalQ % 4) * 15;
  const hh = String(dispH).padStart(2, '0');
  const mm = String(dispM).padStart(2, '0');
  const mood =
    h < 5.5 ? '静谧星夜 · 万家灯火' :
    h < 7.5 ? '晨光初照 · 书声朗朗' :
    h < 11.5 ? '晴空万里 · 活力校园' :
    h < 15.8 ? '正午暖阳 · 绿荫如盖' :
    h < 18.6 ? '黄金日落 · 晚霞映湖' :
    h < 20.2 ? '暮色华灯 · 钟楼流光' :
    '万家灯火 · 璀璨夜色';
  emitTourCaption(`24h 光影延时 · ${hh}:${mm}`, mood);
}

function startTourMode(mode) {
  const valid = ['none', 'orbit', 'drone_tour', 'timelapse', 'shuttle_chase'].includes(mode) ? mode : 'none';
  const prevMode = state.tourMode;
  state.tourMode = valid;
  state.cameraAnim = null;
  tourState.elapsed = 0;
  tourState.lastCaptionKey = '';

  if (prevMode === 'timelapse' && valid !== 'timelapse') {
    tourState.timelapseBand = '';
    applyLightingMode(state.lightingMode);
  }

  if (valid === 'none') {
    if (state.immersiveMode) {
      emitTourCaption('自由漫游', '双指缩放旋转 · 轻点屏幕唤出菜单');
    }
    return;
  }

  if (valid === 'orbit') {
    emitTourCaption('缓慢环绕展示', '360° 全景微缩新余学院沙盘');
    return;
  }

  if (valid === 'drone_tour') {
    tourState.stops = buildDroneTourStops();
    tourState.stopIdx = 0;
    tourState.phase = 'fly';
    tourState.phaseTime = 0;
    captureDroneFromCam();
    if (tourState.stops.length > 0) {
      emitTourCaption(tourState.stops[0].title, tourState.stops[0].subtitle);
    }
    return;
  }

  if (valid === 'timelapse') {
    tourState.timelapseHour = state.lightingMode === 'night' ? 21.0 : state.lightingMode === 'sunset' ? 16.5 : 6.2;
    tourState.timelapseBand = '';
    tourState.timelapseShadowTimer = 0.35;
    tourState.timelapseAutoOrbit = true;
    return;
  }

  if (valid === 'shuttle_chase') {
    tourState.chaseCar = campusCars.find((c) => c.rp && c.rp.primary) || campusCars[0] || null;
    emitTourCaption('校园巴士跟拍', '低空第一视角穿梭林荫大道');
  }
}

function updateTour(dt) {
  if (!state.ready || state.tourMode === 'none') return;
  tourState.elapsed += dt;

  if (state.tourMode === 'orbit') {
    const c = state.campusCenter;
    const ov = computeOverviewRadius(0.96);
    const targetR = THREE.MathUtils.clamp(ov * 0.78, 420, 860);
    const targetPhi = 0.96 + Math.sin(tourState.elapsed * 0.24) * 0.05;
    const blend = Math.min(1, dt * 1.45);
    camRig.goalTarget.x = THREE.MathUtils.lerp(camRig.goalTarget.x, c.x, blend);
    camRig.goalTarget.z = THREE.MathUtils.lerp(camRig.goalTarget.z, c.z, blend);
    camRig.goalRadius = THREE.MathUtils.lerp(camRig.goalRadius, targetR, blend);
    camRig.goalPhi = THREE.MathUtils.lerp(camRig.goalPhi, targetPhi, blend);
    camRig.goalTheta += dt * 0.135;
    return;
  }

  if (state.tourMode === 'drone_tour') {
    if (!tourState.stops.length) tourState.stops = buildDroneTourStops();
    const stop = tourState.stops[tourState.stopIdx % tourState.stops.length];
    const targetRadius = stop.radius < 0
      ? THREE.MathUtils.clamp(computeOverviewRadius(stop.phi) * 0.80, 440, 880)
      : stop.radius;
    tourState.phaseTime += dt;

    if (tourState.phase === 'fly') {
      const p = Math.min(1, tourState.phaseTime / stop.flyDur);
      const ease = p < 0.5 ? 4 * p * p * p : 1 - Math.pow(-2 * p + 2, 3) / 2;
      const dTheta = wrapDeltaAngle(stop.thetaStart - tourState.fromTheta);
      camRig.goalTarget.set(
        THREE.MathUtils.lerp(tourState.fromTarget.x, stop.pos.x, ease),
        0,
        THREE.MathUtils.lerp(tourState.fromTarget.z, stop.pos.z, ease)
      );
      camRig.goalRadius = THREE.MathUtils.lerp(tourState.fromRadius, targetRadius, ease);
      camRig.goalPhi = THREE.MathUtils.lerp(tourState.fromPhi, stop.phi, ease);
      camRig.goalTheta = tourState.fromTheta + dTheta * ease;
      if (p >= 1) {
        tourState.phase = 'dwell';
        tourState.phaseTime = 0;
      }
    } else {
      const p = Math.min(1, tourState.phaseTime / stop.dwellDur);
      camRig.goalTarget.set(stop.pos.x, 0, stop.pos.z);
      camRig.goalRadius = targetRadius * (1.0 - Math.sin(p * Math.PI) * 0.055);
      camRig.goalPhi = stop.phi + Math.sin(p * Math.PI) * 0.03;
      camRig.goalTheta = stop.thetaStart + stop.thetaSweep * p;
      if (p >= 1) {
        tourState.stopIdx = (tourState.stopIdx + 1) % tourState.stops.length;
        tourState.phase = 'fly';
        tourState.phaseTime = 0;
        captureDroneFromCam();
        const nextStop = tourState.stops[tourState.stopIdx];
        emitTourCaption(nextStop.title, nextStop.subtitle);
      }
    }
    return;
  }

  if (state.tourMode === 'timelapse') {
    updateTimelapseLighting(dt);
    if (tourState.timelapseAutoOrbit && !camRig.interacting) {
      const focus = getFeatureCenterOrFallback(['library_clock_tower', 'swan_lake'], state.campusCenter);
      const ov = computeOverviewRadius(0.98);
      const targetR = THREE.MathUtils.clamp(ov * 0.68, 380, 720);
      const blend = Math.min(1, dt * 1.1);
      camRig.goalTarget.x = THREE.MathUtils.lerp(camRig.goalTarget.x, focus.x, blend);
      camRig.goalTarget.z = THREE.MathUtils.lerp(camRig.goalTarget.z, focus.z, blend);
      camRig.goalRadius = THREE.MathUtils.lerp(camRig.goalRadius, targetR, blend);
      camRig.goalPhi = THREE.MathUtils.lerp(camRig.goalPhi, 1.01, blend);
      camRig.goalTheta += dt * 0.085;
    }
    return;
  }

  if (state.tourMode === 'shuttle_chase') {
    const car = tourState.chaseCar || campusCars[0];
    if (!car) return;
    const s = sampleTrafficPoint(car.rp.pts, car.rp.len, car.t);
    const heading = car.dir > 0 ? s.ang : s.ang + Math.PI;
    const lookAheadX = car.mesh.position.x + Math.cos(heading) * 16;
    const lookAheadZ = car.mesh.position.z + Math.sin(heading) * 16;
    const desiredTheta = Math.atan2(-Math.cos(heading), -Math.sin(heading)) + 0.26;
    const blend = Math.min(1, dt * 3.0);
    camRig.goalTarget.x = THREE.MathUtils.lerp(camRig.goalTarget.x, lookAheadX, blend);
    camRig.goalTarget.z = THREE.MathUtils.lerp(camRig.goalTarget.z, lookAheadZ, blend);
    camRig.goalRadius = THREE.MathUtils.lerp(camRig.goalRadius, 88, Math.min(1, dt * 2.0));
    camRig.goalPhi = THREE.MathUtils.lerp(camRig.goalPhi, 1.17, Math.min(1, dt * 2.0));
    camRig.goalTheta += wrapDeltaAngle(desiredTheta - camRig.goalTheta) * Math.min(1, dt * 2.0);
  }
}

// ---------------- 暴露给 Android 原生的控制 API ----------------
window.campus3d = {
  setTheme(dark) {
    applyLightingMode(dark ? 'night' : 'day');
  },
  setLightingMode(mode) {
    if (state.tourMode === 'timelapse') {
      state.lightingMode = mode === 'sunset' ? 'sunset' : mode === 'night' ? 'night' : 'day';
      return;
    }
    applyLightingMode(mode);
  },
  setImmersiveMode(enabled) {
    const next = !!enabled;
    state.immersiveMode = next;
    state.labelsFrameDirty = true;
    coursePinsGroup.visible = !next;
    if (!next && state.tourMode !== 'none') {
      startTourMode('none');
    }
  },
  setTourMode(mode) {
    startTourMode(mode);
  },
  setLabelsVisible(visible) {
    state.showLabels = !!visible;
    state.labelsFrameDirty = true;
    if (!state.showLabels) hideAllLabels();
  },
  setCategory(categoryKey) {
    state.selectedCategory = categoryKey || null;
    state.labelsOrderDirty = true;
    state.labelsFrameDirty = true;
    refreshFeatureAppearances();
  },
  setSelectedFeature(featureId, shouldFly) {
    state.selectedFeatureId = featureId || null;
    state.labelsOrderDirty = true;
    state.labelsFrameDirty = true;
    refreshFeatureAppearances();
    if (shouldFly && featureId) {
      const f = state.featureMap.get(featureId);
      if (f) {
        const span = Math.max(f.maxX - f.minX, f.maxZ - f.minZ, 40);
        focusOnPoint(f.center.x, f.center.z, Math.min(460, Math.max(200, span * 2.5)));
      }
    }
  },
  setRoute(waypointsPairs, alongRoad) {
    if (!Array.isArray(waypointsPairs) || waypointsPairs.length < 2) {
      state.routeWaypoints = null;
      state.routeAlongRoad = false;
    } else {
      state.routeWaypoints = waypointsPairs.map(([x, z]) => ({ x, z }));
      state.routeAlongRoad = !!alongRoad;
    }
    rebuildRouteLine();
  },
  setSurveyOverlay(savedPaths, activePath, pois) {
    while (surveyOverlayGroup.children.length > 0) {
      const child = surveyOverlayGroup.children.pop();
      child.geometry?.dispose?.();
      child.material?.dispose?.();
    }
    // 已保存踩点轨迹使用柔和立管（仅在开启 Debug 踩点工具面板时显示）
    if (Array.isArray(savedPaths)) {
      const savedMat = new THREE.MeshBasicMaterial({ color: 0x10B981, transparent: true, opacity: 0.85 });
      for (const pts of savedPaths) {
        if (!Array.isArray(pts) || pts.length < 2) continue;
        const vecs = pts.map(([x, z]) => new THREE.Vector3(x, 1.4, z));
        const curve = new THREE.CatmullRomCurve3(vecs);
        surveyOverlayGroup.add(new THREE.Mesh(
          new THREE.TubeGeometry(curve, Math.max(12, pts.length * 4), 0.65, 6, false),
          savedMat
        ));
      }
    }
    if (Array.isArray(activePath) && activePath.length > 0) {
      const dotGeom = new THREE.SphereGeometry(2.1, 10, 10);
      const dotMat = new THREE.MeshBasicMaterial({ color: 0xFF5722 });
      for (const [x, z] of activePath) {
        const m = new THREE.Mesh(dotGeom, dotMat);
        m.position.set(x, 2.2, z);
        surveyOverlayGroup.add(m);
      }
      if (activePath.length >= 2) {
        const vecs = activePath.map(([x, z]) => new THREE.Vector3(x, 2.0, z));
        const curve = new THREE.CatmullRomCurve3(vecs);
        surveyOverlayGroup.add(new THREE.Mesh(
          new THREE.TubeGeometry(curve, Math.max(16, activePath.length * 6), 1.15, 6, false),
          new THREE.MeshBasicMaterial({ color: 0xFF5722 })
        ));
      }
    }
    if (Array.isArray(pois)) {
      const pinGeom = new THREE.ConeGeometry(3.2, 8.5, 10);
      pinGeom.rotateX(Math.PI);
      const pinMat = new THREE.MeshStandardMaterial({
        color: 0xF59E0B,
        emissive: 0xD97706,
        emissiveIntensity: 0.4,
        roughness: 0.3,
      });
      for (const item of pois) {
        if (!Array.isArray(item) || item.length < 2) continue;
        const [x, z] = item;
        const pin = new THREE.Mesh(pinGeom, pinMat);
        pin.position.set(x, 5.2, z);
        surveyOverlayGroup.add(pin);
      }
    }
  },
  setTodayCourses(idsArray) {
    state.todayCourseIds = new Set(Array.isArray(idsArray) ? idsArray : []);
    state.labelsOrderDirty = true;
    state.labelsFrameDirty = true;
    rebuildTodayCoursePins();
  },
  setUserLocation(x, z, headingDeg, insideCampus, simulated) {
    if (x == null || z == null || !insideCampus) {
      state.userLoc = null;
      userMarkerGroup.visible = false;
      return;
    }
    state.userLoc = { x, z, heading: headingDeg, insideCampus: true, simulated: !!simulated };
    userMarkerGroup.visible = true;
    userMarkerGroup.position.set(x, 0, z);
    const dotHex = simulated ? 0x7B5CFF : 0x1976F3;
    userOrbCoreMat.color.setHex(dotHex);
    userOrbCoreMat.emissive.setHex(dotHex);
    userPulseMat.color.setHex(dotHex);
    if (typeof headingDeg === 'number' && !Number.isNaN(headingDeg) && !simulated) {
      userCone.visible = true;
      userCone.rotation.z = ((90 - headingDeg) * Math.PI) / 180;
    } else {
      userCone.visible = false;
    }
  },
  focusPoint(x, z, zoomHint) {
    const dist = zoomHint ? Math.max(440, 1080 / zoomHint) : 580;
    focusOnPoint(x, z, dist);
  },
  resetOverview() {
    resetCameraOverview(true);
  },
};

// ---------------- 主渲染循环 ----------------
window.addEventListener('resize', () => {
  camera.aspect = window.innerWidth / window.innerHeight;
  updateCameraBoundsForViewport();
  renderer.setSize(window.innerWidth, window.innerHeight);
  state.labelsFrameDirty = true;
});

const clock = new THREE.Clock();
let prevTime = 0;

function animate() {
  requestAnimationFrame(animate);
  const t = clock.getElapsedTime();
  const dt = Math.min(0.05, Math.max(0, t - prevTime));
  prevTime = t;

  if (campusCars.length > 0) {
    for (const c of campusCars) {
      c.t += (c.speed * dt / c.rp.len) * c.dir;
      if (c.t > 1) { c.t = 1; c.dir = -1; }
      else if (c.t < 0) { c.t = 0; c.dir = 1; }
      const s = sampleTrafficPoint(c.rp.pts, c.rp.len, c.t);
      const heading = c.dir > 0 ? s.ang : s.ang + Math.PI;
      const nx = -Math.sin(heading) * c.laneOffset;
      const nz = Math.cos(heading) * c.laneOffset;
      c.mesh.position.set(s.x + nx, 0.16, s.z + nz);
      c.mesh.rotation.y = -heading;
    }
  }

  if (state.cameraAnim) {
    const a = state.cameraAnim;
    const p = Math.min(1, (performance.now() - a.startTime) / a.duration);
    const ease = 1 - Math.pow(1 - p, 3);
    camRig.goalTarget.lerpVectors(a.fromTarget, a.toTarget, ease);
    camRig.goalRadius = THREE.MathUtils.lerp(a.fromRadius, a.toRadius, ease);
    camRig.goalPhi = THREE.MathUtils.lerp(a.fromPhi, a.toPhi, ease);
    camRig.goalTheta = THREE.MathUtils.lerp(a.fromTheta, a.toTheta, ease);
    syncCameraFromRig(true);
    if (p >= 1) state.cameraAnim = null;
  } else {
    updateTour(dt);
    controls.update();
  }

  if (userMarkerGroup.visible) {
    const pulse = (t * 0.75) % 1;
    const s = 0.8 + pulse * 1.9;
    userPulseRing.scale.set(s, s, 1);
    userPulseMat.opacity = (1 - pulse) * 0.45;
    userOrbCore.position.y = 4.6 + Math.sin(t * 3.0) * 0.65;
  }

  if (selectionRingGroup.visible) {
    selectionRingMat.opacity = 0.48 + Math.sin(t * 3.5) * 0.32;
  }

  if (routeCurveObj && routeRunnerOrb) {
    const u = (t * 0.28) % 1;
    routeCurveObj.getPointAt(u, routeRunnerOrb.position);
    routeRunnerOrb.position.y += 1.2;
  }

  waterBumpTex.offset.x += dt * 0.028;
  waterBumpTex.offset.y += dt * 0.018;

  for (const pin of coursePinsGroup.children) {
    pin.position.y = pin.userData.baseY + Math.sin(t * 2.6 + pin.position.x) * 1.8;
    pin.rotation.y = t * 1.4;
  }

  renderer.render(scene, camera);
  if (state.ready) updateLabels();
}

animate();
loadCampus().catch((err) => {
  console.error('Failed to load 3D campus:', err);
});
