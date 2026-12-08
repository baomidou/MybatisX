package ${baseInfo.packageName}

import ${tableClass.fullClassName}
import com.baomidou.mybatisplus.extension.service.IService

/**
 * @author ${author!}
 * @description 针对表【${tableClass.tableName}<#if tableClass.remark?has_content>(${tableClass.remark!})</#if>】的数据库操作Service
 * @createDate ${.now?string('yyyy-MM-dd HH:mm:ss')}
 */
interface ${baseInfo.fileName} : IService<${tableClass.shortClassName}>
