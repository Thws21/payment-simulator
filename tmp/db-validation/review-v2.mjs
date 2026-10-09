import fs from 'node:fs/promises';
import {PGlite} from '@electric-sql/pglite';
const db=new PGlite();
await db.exec(await fs.readFile('D:/Cty/payment-simulator/backend/src/main/resources/db/migration/V1__initial_acq_schema.sql','utf8'));
try{await db.exec(await fs.readFile('D:/Cty/tmp/db-validation/proposed-v2.sql','utf8'));console.log('V2 PASS');}catch(e){console.log(JSON.stringify({code:e.code,message:e.message}));}
await db.close();
