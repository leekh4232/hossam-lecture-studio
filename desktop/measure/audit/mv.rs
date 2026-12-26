use std::{env,fs};
fn main(){let a:Vec<String>=env::args().collect(); println!("remove {:?}",fs::remove_file(&a[2])); println!("rename {:?}",fs::rename(&a[1],&a[2]));}
