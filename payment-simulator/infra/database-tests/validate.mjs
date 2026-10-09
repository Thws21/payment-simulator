// Kiểm tra migration trên PostgreSQL nhúng; không chạm database đang chạy.
import fs from 'node:fs/promises';
import { PGlite } from '@electric-sql/pglite';
const db = new PGlite();
await db.exec(await fs.readFile(new URL('../../backend/src/main/resources/db/migration/V1__initial_acq_schema.sql', import.meta.url),'utf8'));
const results=[];
async function one(sql,args=[]) { return (await db.query(sql,args)).rows[0]; }
async function blocked(name,sql,args=[]) {
 try {await db.query(sql,args);} catch(e) {results.push({name,result:'PASS',code:e.code}); return;}
 throw new Error('Ràng buộc không chặn: '+name);
}
const user=(await one("INSERT INTO app_users(username,password_hash,role) VALUES ('tester','TEST_ONLY_NOT_A_LOGIN_HASH','TESTER') RETURNING id")).id;
const profiles={}, connections={}, templates={}, policies={}, terminals={};
for(const env of ['MOCK','WAY4']){
 profiles[env]=(await one("INSERT INTO test_profiles(environment,code,display_name,masked_identifier,credential_ref) VALUES ($1,'P1','Hồ sơ thử','****1111','test-fixture:v1') RETURNING id",[env])).id;
 const merchant=(await one("INSERT INTO merchants(environment,code,communication_code,name) VALUES ($1,'M1','M-CODE','Merchant thử') RETURNING id",[env])).id;
 terminals[env]={};
 terminals[env].POS=(await one("INSERT INTO terminals(environment,code,communication_code,terminal_type,merchant_id,name) VALUES ($1,'POS1','P-CODE','POS',$2,'POS thử') RETURNING id",[env,merchant])).id;
 terminals[env].ATM=(await one("INSERT INTO terminals(environment,code,communication_code,terminal_type,operator_name,name) VALUES ($1,'ATM1','A-CODE','ATM','Đơn vị thử','ATM thử') RETURNING id",[env])).id;
 const cp=(await one("INSERT INTO connection_profiles(environment,code,name) VALUES ($1,'C1','Kết nối thử') RETURNING id",[env])).id;
 connections[env]=(await one("INSERT INTO connection_versions(profile_id,environment,version_no,settings,created_by) VALUES ($1,$2,1,'{}',$3) RETURNING id",[cp,env,user])).id;
 templates[env]={};
 for(const type of ['RETAIL','CASH','BALANCE_INQUIRY','REVERSAL'])
 templates[env][type]=(await one("INSERT INTO message_template_versions(environment,code,version_no,transaction_type,definition,source_reference,created_by) VALUES ($1,$2,1,$2,'{}','TEST ONLY',$3) RETURNING id",[env,type,user])).id;
 policies[env]=(await one("INSERT INTO reversal_policy_versions(environment,code,version_no,rules,source_reference,created_by) VALUES ($1,'P1',1,'{}','TEST ONLY',$2) RETURNING id",[env,user])).id;
}
let seq=0;
function input(type='RETAIL',extra={}){
 const env=extra.environment||'MOCK'; const tt=type==='CASH'?'ATM':'POS';
 return {environment:env,transaction_type:type,requested_by:user,idempotency_key:'k'+(++seq),
 request_hash:'a'.repeat(64),source_profile_id:profiles[env],terminal_id:terminals[env][tt],
 terminal_type:tt,connection_version_id:connections[env],message_template_version_id:templates[env][type],
 amount_minor:type==='BALANCE_INQUIRY'?null:100000,currency:'VND',request_snapshot:{source:'****1111'},
 business_outcome:type==='REVERSAL'?null:'NOT_EVALUATED',reversal_outcome:type==='REVERSAL'?'NOT_EVALUATED':null,
 cash_outcome:type==='CASH'?'NOT_ATTEMPTED':null,...extra};
}
function insert(o){
 const keys=Object.keys(o);return {sql:'INSERT INTO transaction_executions ('+keys.join(',')+') VALUES ('+keys.map((_,i)=>'$'+(i+1)).join(',')+') RETURNING *',args:Object.values(o)};
}
async function create(o){const {sql,args}=insert(o);return one(sql,args);}
async function rejectInsert(name,o){const {sql,args}=insert(o);await blocked(name,sql,args);}
async function approve(id){
 await db.query("UPDATE transaction_executions SET delivery_status='SENDING',business_outcome='UNKNOWN',send_started_at=now(),response_deadline_at=now()+interval '30 seconds' WHERE id=$1",[id]);
 await db.query("UPDATE transaction_executions SET delivery_status='RESPONSE_RECEIVED',business_outcome='APPROVED',response_received_at=now(),response_processed_at=now() WHERE id=$1",[id]);
}
const retailInput=input(); const retail=await create(retailInput);
await approve(retail.id);results.push({name:'Retail hợp lệ',result:'PASS'});
await rejectInsert('Khóa chống trùng cùng người dùng',retailInput);
await rejectInsert('Số tiền âm',input('RETAIL',{amount_minor:-1}));
await rejectInsert('Balance có số tiền',input('BALANCE_INQUIRY',{amount_minor:1}));
await rejectInsert('Retail dùng ATM',input('RETAIL',{terminal_id:terminals.MOCK.ATM,terminal_type:'ATM'}));
await rejectInsert('Trộn hồ sơ khác môi trường',input('RETAIL',{source_profile_id:profiles.WAY4}));
await rejectInsert('Dùng sai loại mẫu bản tin',input('RETAIL',{message_template_version_id:templates.MOCK.CASH}));
await blocked('Snapshot bất biến',"UPDATE transaction_executions SET amount_minor=2 WHERE id=$1",[retail.id]);
await blocked('Lịch sử execution không được xóa',"DELETE FROM transaction_executions WHERE id=$1",[retail.id]);
const revInput=input('REVERSAL',{original_execution_id:retail.id,reversal_reason:'TEST',reversal_policy_version_id:policies.MOCK});
await rejectInsert('Reversal khác số tiền',{...revInput,amount_minor:200000});
await rejectInsert('Reversal khác môi trường',input('REVERSAL',{environment:'WAY4',original_execution_id:retail.id,reversal_reason:'TEST',reversal_policy_version_id:policies.WAY4}));
const reversal=await create(revInput);results.push({name:'Reversal toàn phần hợp lệ',result:'PASS'});
await rejectInsert('Reversal thứ hai dù khóa khác',{...revInput,idempotency_key:'second-reversal'});
await rejectInsert('Đảo một Reversal',{...revInput,idempotency_key:'reverse-reversal',original_execution_id:reversal.id});
const pending=await create(input());
await rejectInsert('Reversal của giao dịch chưa gửi',{...revInput,idempotency_key:'not-sent',original_execution_id:pending.id});
const cash=await create(input('CASH'));
await blocked('Trả tiền trước khi chấp nhận',"UPDATE transaction_executions SET cash_outcome='FULL_DISPENSED' WHERE id=$1",[cash.id]);
await approve(cash.id);
await db.query("UPDATE transaction_executions SET cash_outcome='NOT_DISPENSED' WHERE id=$1",[cash.id]);
await blocked('Sửa kết quả trả tiền đã xác nhận',"UPDATE transaction_executions SET cash_outcome='FULL_DISPENSED' WHERE id=$1",[cash.id]);
const late=await create(input('CASH'));
await db.query("UPDATE transaction_executions SET delivery_status='SENDING',business_outcome='UNKNOWN',send_started_at=now()-interval '40 seconds',response_deadline_at=now()-interval '10 seconds' WHERE id=$1",[late.id]);
await db.query("UPDATE transaction_executions SET delivery_status='TIMED_OUT',timed_out_at=response_deadline_at WHERE id=$1",[late.id]);
await db.query("UPDATE transaction_executions SET delivery_status='RESPONSE_RECEIVED',business_outcome='APPROVED',response_received_at=now(),response_processed_at=now(),late_response_received_at=now() WHERE id=$1",[late.id]);
await blocked('Không xóa dấu vết timeout',"UPDATE transaction_executions SET timed_out_at=NULL WHERE id=$1",[late.id]);
await blocked('Không trả tiền khi chấp nhận muộn',"UPDATE transaction_executions SET cash_outcome='FULL_DISPENSED' WHERE id=$1",[late.id]);
await blocked('Phiên bản cấu hình bất biến',"UPDATE connection_versions SET settings='{\"changed\":true}' WHERE id=$1",[connections.MOCK]);
const msg=await one("INSERT INTO messages(environment,connection_version_id,direction,received_at,redacted_fields,redaction_version,parse_status) VALUES ('MOCK',$1,'INBOUND',now(),'{}','v1','VALID') RETURNING id",[connections.MOCK]);
results.push({name:'Lưu phản hồi chưa ghép',result:'PASS'});
await db.query("INSERT INTO message_processing_events(message_id,environment,execution_id,result) VALUES ($1,'MOCK',$2,'APPLIED')",[msg.id,retail.id]);
await blocked('Một message không được áp dụng hai lần',"INSERT INTO message_processing_events(message_id,environment,execution_id,result) VALUES ($1,'MOCK',$2,'APPLIED')",[msg.id,retail.id]);
const tables=(await db.query("SELECT tablename FROM pg_tables WHERE schemaname='public' ORDER BY tablename")).rows;
await fs.writeFile(new URL('../../docs/database-validation.json', import.meta.url),JSON.stringify({engine:'PGlite (PostgreSQL nhúng)',tables:tables.map(r=>r.tablename),results},null,2));
console.log(JSON.stringify({tables:tables.length,checks:results.length,allPassed:true},null,2));
await db.close();
