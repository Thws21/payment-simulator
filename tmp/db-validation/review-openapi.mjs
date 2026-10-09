import SwaggerParser from '@apidevtools/swagger-parser';
try {const api=await SwaggerParser.validate('D:/Cty/tmp/db-validation/proposed-openapi.yaml'); console.log(JSON.stringify({valid:true,paths:Object.keys(api.paths).length,schemas:Object.keys(api.components.schemas).length}));} catch(e){console.log(String(e));process.exitCode=1;}
