const fs = require('fs')
const path = require('path')

// 项目需要 production 的 JS 压缩来把单页脚本控制在手环上限以内，
// 但安装包必须继续使用原来的 debug 证书，否则手环会拒绝覆盖安装。
function debugSign() {
  const dir = path.join(__dirname, 'sign', 'debug')
  return {
    privatekey: fs.readFileSync(path.join(dir, 'private.pem')),
    certificate: fs.readFileSync(path.join(dir, 'certificate.pem'))
  }
}

module.exports = {
  mode: 'production',
  signRequest: debugSign
}
