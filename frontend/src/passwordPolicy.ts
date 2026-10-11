const common = new Set(['password123','password1234','password12345','password123456','admin123456','administrator123','qwerty123456','qwertyuiop123','abc12345678','welcome123','welcome123456','changeme123'])
const normalize=(value:string)=>value.toLowerCase().replace(/[^a-z0-9]/g,'')
export function passwordRules(password:string,username='') {
  const account=normalize(username),value=normalize(password)
  return [
    {label:'长度为 10–72 位',met:password.length>=10&&password.length<=72},
    {label:'包含大写英文字母 A–Z',met:/[A-Z]/.test(password)},
    {label:'包含小写英文字母 a–z',met:/[a-z]/.test(password)},
    {label:'包含数字 0–9',met:/[0-9]/.test(password)},
    {label:'包含半角特殊符号，如 ! @ #',met:/[\x21-\x2F\x3A-\x40\x5B-\x60\x7B-\x7E]/.test(password)},
    {label:'仅使用上述字符，不含空格或其他空白',met:/^[\x21-\x7E]+$/.test(password)},
    {label:'不使用常见弱密码，不包含账号名称',met:!!password&&!common.has(value)&&!(account.length>=3&&value.includes(account))}
  ]
}
export function passwordProblem(password:string,username='') {
  return passwordRules(password,username).find(rule=>!rule.met)?.label
}
