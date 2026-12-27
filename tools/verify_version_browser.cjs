const {chromium}=require(process.env.WGE_PLAYWRIGHT_MODULE||'playwright');
const fs=require('node:fs'),assert=require('node:assert/strict'),path=require('node:path');
(async()=>{
 const browser=await chromium.launch({channel:'chrome',headless:true});
 try{
  const context=await browser.newContext({viewport:{width:1440,height:920}}),page=await context.newPage(),errors=[],tiles=[];
  page.on('pageerror',error=>errors.push(error.message));page.on('dialog',dialog=>dialog.accept());
  page.on('response',async response=>{if(response.url().endsWith('/api/tile')&&response.status()===200){try{const request=JSON.parse(response.request().postData());tiles.push(request.target);}catch{}}});
  await page.goto((process.env.WGE_PREVIEW_URL||'http://127.0.0.1:8885')+'/?review=versions',{waitUntil:'domcontentloaded'});
  await page.waitForFunction(()=>window.WgeProfiles?.catalog);await page.locator('#newMapButton').click();
  await page.locator('#sourceButton').click();await page.locator('#workspaceJsonInput').fill(JSON.stringify({generation_version:4,enabled:true,name:'Version verification',entries:[{x:0,z:0,radius:512,coast:{beach_width_blocks:16,shallow_ocean_width_blocks:128}}]}));await page.locator('#applySourceButton').click();await page.locator('#sourceDialog').waitFor({state:'hidden'});
  await page.locator('#editorSeed').fill('2');await page.locator('#editorSeed').press('Enter');
  await page.waitForFunction(()=>WgePreview.snapshot().seed==='2'&&JSON.parse(WgePreview.snapshot().document).name==='Version verification',{},{timeout:60000});
  await page.waitForFunction(()=>typeof lastBiomeMap!=='undefined'&&lastBiomeMap,{},{timeout:60000});
  console.log('Initial exact map ready');
  const original=await page.evaluate(()=>WgePreview.snapshot().document);
  await page.locator('#minecraftVersion').selectOption('forge-1.20.1');await page.waitForFunction(()=>WgeProfiles.selection.target==='forge-1.20.1'&&!WgeProfiles.changingTarget);
  assert.ok((await page.locator('#minecraftVersionStatus').textContent()).includes('1.21.1'));assert.equal(await page.locator('#importModpackButton').isDisabled(),true);
  await page.locator('#minecraftVersion').press('Enter');
  await page.waitForFunction(()=>document.getElementById('minecraftVersionStatus').textContent.includes('1.20.1'),{},{timeout:60000});
  await page.waitForFunction(()=>typeof lastBiomeMap!=='undefined'&&lastBiomeMap,{},{timeout:60000});assert.equal(await page.evaluate(()=>WgePreview.snapshot().document),original);
  const downloadPromise=page.waitForEvent('download');await page.locator('#saveProjectButton').click();const download=await downloadPromise;const project=JSON.parse(fs.readFileSync(await download.path(),'utf8'));assert.equal(project.editor.target,'forge-1.20.1');assert.equal(project.config.generation_version,4);assert.equal(project.config.editor,undefined);
  await page.locator('#undoBrush').click();await page.waitForFunction(()=>WgeProfiles.target==='neoforge-1.21.1'&&!WgeProfiles.changingTarget);
  await page.locator('#redoBrush').click();await page.waitForFunction(()=>WgeProfiles.target==='forge-1.20.1'&&!WgeProfiles.changingTarget);
  await page.locator('#minecraftVersion').selectOption('neoforge-1.21.1');await page.locator('#editorSeed').fill('3');await page.locator('#editorSeed').press('Enter');
  await page.locator('#minecraftVersion').selectOption('forge-1.20.1');await page.locator('#editorSeed').fill('4');await page.locator('#editorSeed').press('Enter');
  await page.waitForFunction(()=>WgePreview.snapshot().seed==='4'&&document.getElementById('minecraftVersionStatus').textContent.includes('1.20.1'),{},{timeout:60000});
  assert.equal(JSON.parse(await page.evaluate(()=>WgePreview.snapshot().document)).generation_version,4);
  await page.locator('#projectInput').setInputFiles({name:'saved-project.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(project))});await page.waitForFunction(()=>document.getElementById('editorSeed').value==='2'&&WgeProfiles.target==='forge-1.20.1');
  const portable={...project.config};await page.locator('#projectInput').setInputFiles({name:'portable-preset.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(portable))});await page.waitForFunction(()=>WgeProfiles.target==='forge-1.20.1'&&!WgeProfiles.changingTarget);
  const old={...project,editor:{}};await page.locator('#projectInput').setInputFiles({name:'legacy-project.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(old))});await page.waitForFunction(()=>WgeProfiles.target==='neoforge-1.21.1'&&!WgeProfiles.changingTarget);
  assert.ok(tiles.includes('forge-1.20.1'));assert.ok(tiles.includes('neoforge-1.21.1'));assert.deepEqual(errors,[]);
  await page.screenshot({path:path.join(__dirname,'../build/version-workspace.png'),fullPage:true});
  const report={isolated_browser:true,real_java_api:true,draft_version_preserves_preview:true,enter_applies_version:true,undo_redo_version:true,project_target_roundtrip:true,portable_preset_keeps_target:true,legacy_project_defaults_neoforge:true,rapid_apply_latest_wins:true,geometry_generation_unchanged:true,both_version_tiles:true,page_errors:errors};fs.writeFileSync(path.join(__dirname,'../build/version-browser-verification.json'),JSON.stringify(report,null,2));console.log(JSON.stringify(report));
 }catch(error){for(const context of browser.contexts())for(const page of context.pages()){console.log(await page.evaluate(()=>({editor:document.getElementById('editorStatus').textContent,hud:document.getElementById('previewHud').textContent,profile:document.getElementById('profileStatus').textContent,info:document.getElementById('stateBadge').textContent,version:document.getElementById('minecraftVersionStatus').textContent,document:window.WgePreview?.snapshot()})));await page.screenshot({path:path.join(__dirname,'../build/version-browser-failure.png')});}throw error;}finally{await browser.close();}
})().catch(error=>{console.error(error);process.exitCode=1});
