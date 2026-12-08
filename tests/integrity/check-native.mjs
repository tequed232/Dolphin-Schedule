import {readFile,access,mkdir,writeFile} from 'node:fs/promises';
import assert from 'node:assert/strict';
import vm from 'node:vm';

const read=file=>readFile(file,'utf8');
const [manifest,gradle,properties,pkg,reader,extract,decoder,calendarScreen]=await Promise.all([
 'app/src/main/AndroidManifest.xml','app/build.gradle.kts','gradle.properties','package.json',
 'app/src/main/kotlin/com/dolphin/schedule/data/LegacyDataReader.kt',
 'app/src/main/assets/academic/extract.js','app/src/main/kotlin/com/dolphin/schedule/importing/SpreadsheetDecoder.kt',
 'app/src/main/kotlin/com/dolphin/schedule/ui/settings/SystemCalendarScreen.kt',
].map(read));
const version=properties.match(/^dolphinVersion=(\d+\.\d+\.\d+)\s*$/m)?.[1];
assert.ok(version,'缺少统一应用版本');
assert.match(gradle,/providers\.gradleProperty\("dolphinVersion"\)/);
assert.match(gradle,/dependsOn\(syncLegal, syncSpreadsheet\)/);
assert.doesNotMatch(gradle,/buildUi|syncUi|vite|ui\/src/);
assert.deepEqual(Object.keys(JSON.parse(pkg).dependencies),['@e965/xlsx']);
const permissions=[...manifest.matchAll(/<uses-permission\b[^>]*android:name="([^"]+)"/g)].map(m=>m[1]).sort();
assert.deepEqual(permissions,[
 'android.permission.ACCESS_NETWORK_STATE','android.permission.INTERNET','android.permission.POST_NOTIFICATIONS',
 'android.permission.POST_PROMOTED_NOTIFICATIONS','android.permission.READ_CALENDAR','android.permission.RECEIVE_BOOT_COMPLETED',
 'android.permission.WRITE_CALENDAR',
]);
assert.match(calendarScreen,/ActivityResultContracts\.RequestMultiplePermissions\(\)/);
assert.match(calendarScreen,/permissions\.all \{ context\.checkSelfPermission\(it\)==PackageManager\.PERMISSION_GRANTED \}\)readCalendars\(\)\s+else request\.launch\(permissions\)/);
assert.equal([...manifest.matchAll(/android.intent.category.LAUNCHER/g)].length,1);
assert.match(manifest,/<activity android:name="\.NativeActivity"[\s\S]*?<category android:name="android.intent.category.LAUNCHER"/);
assert.doesNotMatch(manifest,/MainActivity|ReminderReceiver|Calendar|android.intent.action.BOOT_COMPLETED|SCHEDULE_EXACT_ALARM/);
assert.match(manifest,/AcademicCheckJobService" android:permission="android.permission.BIND_JOB_SERVICE"/);
for(const retired of ['ui/src','app/src/main/kotlin/com/dolphin/schedule/MainActivity.kt','app/src/main/kotlin/com/dolphin/schedule/CalendarSync.kt','app/src/main/kotlin/com/dolphin/schedule/SystemHolidays.kt','app/src/main/kotlin/com/dolphin/schedule/ReminderScheduler.kt']) {
 assert.equal(await access(retired).then(()=>true,()=>false),false,`废弃实现仍存在：${retired}`);
}
assert.match(reader,/indexedDB\.open\('dolphin-schedule'\)/);
assert.match(reader,/allowFileAccess=false/);
assert.doesNotMatch(reader,/addJavascriptInterface|addWebMessageListener/);
assert.match(decoder,/allowFileAccess=false;web.settings.allowContentAccess=false/);
assert.match(decoder,/WebResourceResponse\("text\/plain","utf-8",403/);
assert.doesNotMatch(decoder,/addJavascriptInterface|addWebMessageListener/);
// 提取器拒绝错误站点和未完成页面，不触碰用户凭据。
const script=new vm.Script(extract.replace('export default async function','async function')+'\nextractAcademicDocument()');
const wrongOrigin=await script.runInNewContext({location:{origin:'https://example.invalid',hash:''}});
assert.match(wrongOrigin.error,/个人学期课表/);
const loading=await script.runInNewContext({location:{origin:'https://jwxt.gdcmxy.edu.cn:1004',hash:'#/jwxt/js/student/personal/studentSchedule'},document:{readyState:'loading'}});
assert.match(loading.error,/仍在加载/);
const timetableHeader={cells:['节次',...Array.from('一二三四五六日',day=>`星期${day}`)].map(innerText=>({innerText}))};
const table=(rows,visible=true)=>({rows,getClientRects:()=>visible?[{}]:[]});
const cell=(innerText='',boxes=[])=>({
 innerText,rowSpan:1,colSpan:1,
 querySelectorAll:selector=>selector==='[class*="styles-courseBox-"]'?boxes:[],
});
const courseFields={'时间':'1-2周（第1节）','教师':'合成教师','地点':'1栋101'};
const courseBox={
 querySelector(selector){
  if(selector==='[class*="styles-subject-"]')return {innerText:'合成课程'};
  const field=selector.match(/^img\[alt="(.+)"\]$/)?.[1];
  return field in courseFields?{parentElement:{innerText:courseFields[field]}}:null;
 },
};
const lessonRow=courseCell=>({cells:[cell('第1节 8:00 - 08:45'),courseCell,...Array.from({length:6},()=>cell())]});
const screenRow=lessonRow(cell('合成课程',[courseBox]));
const periodFixture=(periodMode,row=screenRow)=>({
 location:{origin:'https://jwxt.gdcmxy.edu.cn:1004',hash:'#/jwxt/js/student/personal/studentSchedule'},
 document:{
  readyState:'complete',
  body:{innerText:'2026-2027-1学年学期'},
  querySelectorAll:selector=>selector==='table'?[table([timetableHeader]),table([row]),table([screenRow],false)]:[],
  querySelector:selector=>({'#oddOrDouble':periodMode,'#startWeek':{value:'1'},'#stopWeek':{value:'2'}})[selector]??null,
 },
 getComputedStyle:()=>({visibility:'visible'}),
 AbortController,setTimeout,clearTimeout,
 fetch:async (url,options)=>{
  assert.equal(url,'/api/baseInfo/semester/selectCurrentXnXq');
  assert.equal(options.credentials,'same-origin');
  assert.equal(options.redirect,'error');
  return {ok:true,json:async()=>({code:200,data:{semester:'2026-2027-1',ksrq:'2026-09-01'}})};
 },
});
const largePeriods=await script.runInNewContext(periodFixture({checked:true}));
assert.equal(largePeriods.reason,'largePeriods');
assert.match(largePeriods.error,/大节次/);
assert.equal(largePeriods.rows,undefined);
const unknownMode=await script.runInNewContext(periodFixture(null));
assert.match(unknownMode.error,/无法确认「大节次」状态/);
assert.equal(unknownMode.rows,undefined);
// 标准节次从屏幕课表读取，隐藏的打印副本不计入导入。
const standard=await script.runInNewContext(periodFixture({checked:false}));
assert.deepEqual(structuredClone(standard),{
 schema:1,school:'gdcmxy',term:'2026-2027-1',startWeek:1,endWeek:2,termStartDate:'2026-09-01',
 rows:[{label:'1',start:'08:00',end:'08:45',cells:[
  [{name:'合成课程',weeks:'1-2',teacher:'合成教师',room:'1栋101'}],[],[],[],[],[],[],
 ]}],
});
const empty=await script.runInNewContext(periodFixture({checked:false},lessonRow(cell())));
assert.match(empty.error,/没有识别到课程/);
assert.equal(empty.rows,undefined);
assert.doesNotMatch(extract,/document\.cookie|localStorage\.getItem|password|addJavascriptInterface/);
const icon=await readFile('app/src/main/res/drawable-nodpi/app_icon.webp');
assert.equal(icon.subarray(0,4).toString(),'RIFF');assert.equal(icon.subarray(8,12).toString(),'WEBP');
for(const license of ['LICENSE','THIRD_PARTY_NOTICES.md','legal/APACHE-2.0.txt'])assert.ok((await read(license)).length>200);
await mkdir('build/evidence',{recursive:true});
await writeFile('build/evidence/native-source-results.json',JSON.stringify({version,permissions,nativeLauncher:true,retiredRuntimeRemoved:true,localMigration:true,extractorGuards:true,localExcelDecoder:true},null,2));
console.log(`PASS 原生入口、通知与周期检查权限、已删功能、版本、迁移、教务提取边界与本地 Excel 解码器（${version}）`);
