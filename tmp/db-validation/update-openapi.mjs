import fs from 'node:fs/promises';
import * as yaml from 'js-yaml';
import SwaggerParser from '@apidevtools/swagger-parser';
const file='D:/Cty/payment-simulator/docs/api/openapi.yaml';
const api=yaml.load(await fs.readFile(file,'utf8'));
api.info.version='0.1.0';
api.info.description+='\nHợp đồng đích MVP. Slice 1 chỉ triển khai các operation có x-implementation-status: implemented-slice1. Chỉ Retail/MOCK/VND/MANUAL được gửi; các nghiệp vụ khác trả 422. Không có kết nối WAY4 thật.';
const implemented=new Set(['POST /auth/login','GET /master-data/profiles','GET /master-data/terminals','POST /executions','GET /executions','POST /executions/resolve','GET /executions/{id}']);
for(const [path,item] of Object.entries(api.paths)){
 for(const [method,operation] of Object.entries(item)){
  if(!['get','post','patch','put','delete'].includes(method))continue;
  operation['x-implementation-status']=implemented.has(method.toUpperCase()+' '+path)?'implemented-slice1':'planned';
  for(const p of operation.parameters||[]){
   if(p.name==='page')p.schema={type:'integer',minimum:0,default:0};
   if(p.name==='size')p.schema={type:'integer',minimum:1,maximum:100,default:20};
  }
 }
}
const common={
 environment:{type:'string',enum:['MOCK','WAY4']},
 code:{type:'string',minLength:1,maxLength:80},
 communicationCode:{type:'string',minLength:1,maxLength:100},
 name:{type:'string',minLength:1,maxLength:200}
};
api.components.schemas.CreateTerminalRequest={oneOf:[
 {type:'object',additionalProperties:false,required:['environment','code','communicationCode','terminalType','merchantId','name'],
 properties:{...common,terminalType:{type:'string',enum:['POS']},merchantId:{type:'string',format:'uuid'},operatorName:{type:'string',nullable:true,enum:[null]}}},
 {type:'object',additionalProperties:false,required:['environment','code','communicationCode','terminalType','operatorName','name'],
 properties:{...common,terminalType:{type:'string',enum:['ATM']},merchantId:{type:'string',nullable:true,enum:[null]},
 operatorName:{type:'string',minLength:1,maxLength:200}}}
]};
const amount=api.components.schemas.CreateExecutionRequest.oneOf[0].properties.amountMinor;
amount.pattern='^[1-9][0-9]{0,18}$';
amount.maxLength=19;
amount.description='Đơn vị nhỏ nhất, tối đa 9223372036854775807. Regex chỉ giới hạn hình thức; backend phải kiểm tra giá trị bigint.';
const balance=api.components.schemas.ExecutionDetailResponse.allOf[1].properties.balanceObservations.items;
balance.required.push('observedAt');balance.properties.observedAt={type:'string',format:'date-time'};
api.paths['/executions/resolve'].post.responses['404']={
 description:'Chưa tìm thấy tại thời điểm tra cứu. Không chứng minh yêu cầu trước chưa tới backend; giữ khóa và nội dung cũ.',
 content:{'application/json':{schema:{$ref:'#/components/schemas/ErrorResponse'}}}
};
api.paths['/executions'].post.responses['422']={description:'Cấu hình/danh mục không khả dụng, hoặc nghiệp vụ chưa triển khai trong Slice 1.',
 content:{'application/json':{schema:{$ref:'#/components/schemas/ErrorResponse'}}}};
api.paths['/executions'].get.description='TESTER chỉ xem giao dịch của mình; ADMIN xem toàn bộ. Sắp xếp acceptedAt DESC, executionId DESC.';
api.paths['/executions/{id}'].get.description='TESTER chỉ xem giao dịch của mình; đối tượng không thuộc quyền trả 404. ADMIN được xem toàn bộ.';
api.paths['/executions/resolve'].post.description='Chỉ đọc. Luôn tra theo subject đã xác thực và Idempotency-Key, kể cả ADMIN. Không mở kết nối WAY4.';
api.paths['/executions'].post.description='202 tạo mới; 200 trùng khóa và dữ liệu. Hash do server tính trên yêu cầu chuẩn hóa, không chứa cấu hình mặc định. Slice 1 chỉ Retail/MOCK, không tự gửi lại khi kết quả gửi chưa rõ.';
const login=api.paths['/auth/login'].post.requestBody.content['application/json'].schema.properties;
login.username.minLength=1;login.username.maxLength=100;
login.password.minLength=1;login.password.maxLength=72;login.password.writeOnly=true;
for(const name of ['CreateProfileRequest','CreateMerchantRequest']){
 const p=api.components.schemas[name].properties;
 if(p.code)Object.assign(p.code,{minLength:1,maxLength:80});
 if(p.communicationCode)Object.assign(p.communicationCode,{minLength:1,maxLength:100});
 if(p.name)Object.assign(p.name,{minLength:1,maxLength:200});
 if(p.displayName)Object.assign(p.displayName,{minLength:1,maxLength:200});
 if(p.maskedIdentifier)Object.assign(p.maskedIdentifier,{minLength:1,maxLength:100});
}
const version=api.paths['/admin/executions/{id}/resolve-review'].post.requestBody.content['application/json'].schema.properties.expectedVersion;
version.minimum=0;version.format='int64';
await SwaggerParser.validate(api);
await fs.writeFile(file,'# Hợp đồng MVP; xem x-implementation-status để biết phần đã triển khai.\n'+yaml.dump(api,{lineWidth:110,noRefs:true}));
console.log('OpenAPI VALID; 7 operations implemented-slice1, remaining planned');
